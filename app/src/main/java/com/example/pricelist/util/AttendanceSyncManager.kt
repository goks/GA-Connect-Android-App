package com.example.pricelist.util

import android.content.Context
import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AttendanceCheckSummary(
    val todayDateKey: String,
    val totalStaff: Int,
    val presentCount: Int,
    val presentNames: List<String>,
    val absentNames: List<String>
)

data class AttendanceSyncOutcome(
    val data: LocalAttendanceData,
    val fetchedFromServer: Boolean,
    val summary: AttendanceCheckSummary
)

/**
 * Shared attendance downloader used by the Admin screen cache and the
 * daily background workers (morning sync + attendance check notification).
 */
object AttendanceSyncManager {
    private const val TAG = "AttendanceSyncManager"

    suspend fun sync(context: Context, forceFullSync: Boolean = false): AttendanceSyncOutcome {
        val db = FirebaseFirestore.getInstance()
        val localCache = AttendanceLocalStore.load(context)

        // 1. Fetch last machine/server sync state from attendance_sync_state
        var serverLastSyncAt = 0L
        runCatchingCancellable {
            val syncSnap = db.collection("attendance_sync_state").get().await()
            for (doc in syncSnap.documents) {
                val ts = doc.epochMillis("last_sync_at")
                    ?: doc.epochMillis("lastSync")
                    ?: doc.epochMillis("timestamp")
                    ?: doc.epochMillis("last_sync")
                    ?: doc.epochMillis("last_attendance_at")
                    ?: 0L
                if (ts > serverLastSyncAt) {
                    serverLastSyncAt = ts
                }
            }
        }

        val hasLocalData = localCache.attendanceList.isNotEmpty() || localCache.staffMaster.isNotEmpty()
        val isServerUnchanged = serverLastSyncAt > 0 && serverLastSyncAt <= localCache.lastSyncAt

        // 2. If server has no new syncs since last pull, reuse local cache
        if (hasLocalData && isServerUnchanged && !forceFullSync) {
            return AttendanceSyncOutcome(
                data = localCache,
                fetchedFromServer = false,
                summary = buildSummary(localCache)
            )
        }

        // 3. Download fresh data from Firestore
        val recordMap = mutableMapOf<String, CachedRecord>()
        val staffMasterMap = mutableMapOf<String, CachedStaff>()
        val deviceList = mutableListOf<CachedDevice>()

        runCatchingCancellable {
            val empSnap = db.collection("attendance_employees").get().await()
            for (doc in empSnap.documents) {
                val masterId = doc.anyString("masterId") ?: doc.anyString("master_id") ?: doc.id
                val empId = doc.anyString("employee_id")
                    ?: doc.anyString("empId")
                    ?: doc.anyString("employeeId")
                    ?: doc.anyString("staffId")
                    ?: doc.anyString("code")
                    ?: doc.anyString("userId")
                    ?: masterId

                val empName = doc.anyString("name")
                    ?: doc.anyString("empName")
                    ?: doc.anyString("employeeName")
                    ?: doc.anyString("staffName")
                    ?: doc.anyString("userName")
                    ?: doc.anyString("email")?.substringBefore("@")
                    ?: empId

                val empEmail = doc.anyString("email")
                    ?: doc.anyString("staffEmail")
                    ?: doc.anyString("empEmail")
                    ?: ""
                val role = doc.anyString("role")
                    ?: doc.anyString("designation")
                    ?: doc.anyString("department")
                    ?: doc.anyString("dept")
                    ?: ""

                if (empId.isNotBlank() || masterId.isNotBlank()) {
                    val employee = CachedStaff(
                        id = empId.ifBlank { masterId },
                        name = empName,
                        email = empEmail,
                        role = role
                    )
                    listOf(
                        doc.id,
                        masterId,
                        empId,
                        doc.anyString("employee_id"),
                        doc.anyString("employeeId"),
                        doc.anyString("staffId"),
                        doc.anyString("code"),
                        doc.anyString("userId")
                    ).filterNotNull().filter { it.isNotBlank() }
                        .forEach { staffMasterMap[it] = employee }
                }
            }
        }.onFailure { Log.w(TAG, "Failed loading attendance employees", it) }

        runCatchingCancellable {
            val devSnap = db.collection("attendance_devices").get().await()
            for (doc in devSnap.documents) {
                val devId = doc.anyString("deviceId") ?: doc.anyString("id") ?: doc.id
                val devName = doc.anyString("name") ?: doc.anyString("deviceName") ?: devId
                val loc = doc.anyString("location") ?: doc.anyString("place") ?: ""
                val status = doc.anyString("status") ?: doc.anyString("state") ?: "Online"
                val lastAct = doc.epochMillis("lastActive")
                    ?: doc.epochMillis("last_sync_at")
                    ?: doc.epochMillis("timestamp")
                    ?: 0L
                deviceList.add(
                    CachedDevice(id = devId, name = devName, location = loc, status = status, lastActive = lastAct)
                )
            }
        }.onFailure { Log.w(TAG, "Failed loading attendance devices", it) }

        runCatchingCancellable {
            val logSnap = db.collection("attendance_logs").get().await()
            for (doc in logSnap.documents) {
                val rec = parseAttendanceDoc(doc, staffMasterMap) ?: continue
                val recKey = "${rec.staffId}_${rec.dateKey}"
                val existing = recordMap[recKey]
                if (existing == null) {
                    recordMap[recKey] = rec
                } else {
                    val earlier = if (existing.lastActive <= rec.lastActive) existing else rec
                    val later = if (existing.lastActive >= rec.lastActive) existing else rec
                    recordMap[recKey] = later.copy(
                        inTime = earlier.inTime.ifBlank { later.inTime },
                        outTime = later.outTime.ifBlank { earlier.outTime },
                        lastActive = maxOf(existing.lastActive, rec.lastActive)
                    )
                }
            }
        }.onFailure { Log.w(TAG, "Failed loading attendance logs", it) }

        val fetchedRecords = recordMap.values.sortedByDescending { it.lastActive }

        // Populate master list independently from records if missing
        for (rec in fetchedRecords) {
            val key = if (rec.staffId.isNotBlank() && rec.staffId != rec.dateKey) rec.staffId
            else rec.staffName.ifBlank { rec.id }
            if (key.isNotBlank() && !staffMasterMap.containsKey(key)) {
                staffMasterMap[key] = CachedStaff(
                    id = key,
                    name = rec.staffName.ifBlank { key },
                    email = rec.staffEmail
                )
            }
        }

        val finalStaffMaster = staffMasterMap.values
            .distinctBy { it.id.trim().lowercase(Locale.ROOT) }
            .sortedBy { it.name }

        val finalSyncTime = if (serverLastSyncAt > 0) serverLastSyncAt else System.currentTimeMillis()

        val data = LocalAttendanceData(
            lastSyncAt = finalSyncTime,
            staffMaster = finalStaffMaster,
            attendanceList = fetchedRecords,
            devices = deviceList
        )
        AttendanceLocalStore.save(context, data)
        AppPrefs.setAttendanceLastSyncTime(context, System.currentTimeMillis())

        return AttendanceSyncOutcome(
            data = data,
            fetchedFromServer = true,
            summary = buildSummary(data)
        )
    }

    fun buildSummary(data: LocalAttendanceData): AttendanceCheckSummary {
        val todayKey = SimpleDateFormat("yyyy_MM_dd", Locale.getDefault()).format(Date())
        val todayRecords = data.attendanceList.filter { it.dateKey == todayKey }

        val presentNames = mutableListOf<String>()
        val absentNames = mutableListOf<String>()

        if (data.staffMaster.isNotEmpty()) {
            for (staff in data.staffMaster) {
                val present = todayRecords.any { rec ->
                    rec.staffId.equals(staff.id, ignoreCase = true) ||
                        (rec.staffName.isNotBlank() && rec.staffName.equals(staff.name, ignoreCase = true)) ||
                        (staff.email.isNotBlank() && rec.staffEmail.equals(staff.email, ignoreCase = true))
                }
                if (present) {
                    presentNames.add(staff.name.ifBlank { staff.id })
                } else {
                    absentNames.add(staff.name.ifBlank { staff.id })
                }
            }
            return AttendanceCheckSummary(
                todayDateKey = todayKey,
                totalStaff = data.staffMaster.size,
                presentCount = presentNames.size,
                presentNames = presentNames,
                absentNames = absentNames
            )
        }

        // No master list available: derive from today's logs
        val derivedPresent = todayRecords
            .map { it.staffName.ifBlank { it.staffId }.ifBlank { it.staffEmail } }
            .filter { it.isNotBlank() }
            .distinct()
        return AttendanceCheckSummary(
            todayDateKey = todayKey,
            totalStaff = derivedPresent.size,
            presentCount = derivedPresent.size,
            presentNames = derivedPresent,
            absentNames = emptyList()
        )
    }

    // ---------------------------------------------------------------------
    // Firestore document parsing helpers (shared with AdminScreen logic)
    // ---------------------------------------------------------------------

    private suspend fun <T> runCatchingCancellable(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    private fun DocumentSnapshot.anyString(field: String): String? = when (val v = get(field)) {
        null -> null
        is String -> v
        is Number -> v.toString()
        is Boolean -> v.toString()
        else -> null
    }

    private fun DocumentSnapshot.anyLong(field: String): Long? = when (val v = get(field)) {
        null -> null
        is Number -> v.toLong()
        is Boolean -> if (v) 1L else 0L
        is String -> v.trim().toLongOrNull()
        else -> null
    }

    private fun DocumentSnapshot.anyDouble(field: String): Double? = when (val v = get(field)) {
        null -> null
        is Number -> v.toDouble()
        is String -> v.trim().toDoubleOrNull()
        else -> null
    }

    private fun DocumentSnapshot.epochMillis(field: String): Long? = when (val v = get(field)) {
        null -> null
        is Timestamp -> v.toDate().time
        is Date -> v.time
        is Number -> v.toLong()
        is String -> v.trim().toLongOrNull()
        else -> null
    }

    private fun parseAnyDateToKey(rawDate: String): String {
        val clean = rawDate.trim()
        if (clean.matches(Regex("\\d{4}_\\d{2}_\\d{2}"))) return clean
        if (clean.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) return clean.replace("-", "_")
        if (clean.length >= 10 && clean.substring(0, 10).matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) {
            return clean.substring(0, 10).replace("-", "_")
        }
        return clean.replace("-", "_").replace("/", "_")
    }

    private fun parseAttendanceDoc(
        doc: DocumentSnapshot,
        staffMasterMap: Map<String, CachedStaff>
    ): CachedRecord? {
        return try {
            val docPath = runCatching { doc.reference.path }.getOrDefault("")
            if (docPath.contains("users/") || docPath.contains("app_users/") || docPath.contains("usage_logs/")) {
                return null
            }
            val rawDocId = doc.id
            val parentDocId = runCatching { doc.reference.parent.parent?.id }.getOrNull()?.takeIf { it.isNotBlank() }

            val rawEmpId = doc.anyString("employee_id")
                ?: doc.anyString("employeeId")
                ?: doc.anyString("masterId")
                ?: doc.anyString("master_id")
                ?: doc.anyString("employeeMasterId")
                ?: doc.anyString("employee_master_id")
                ?: doc.anyString("empId")
                ?: doc.anyString("staffId")
                ?: doc.anyString("code")
                ?: doc.anyString("userId")
                ?: doc.anyString("uid")
                ?: parentDocId
                ?: rawDocId

            val docName = doc.anyString("staffName")
                ?: doc.anyString("name")
                ?: doc.anyString("employeeName")
                ?: doc.anyString("userName")
                ?: doc.anyString("staff_name")
                ?: doc.anyString("user")
                ?: ""

            val docEmail = doc.anyString("email")
                ?: doc.anyString("staffEmail")
                ?: doc.anyString("userEmail")
                ?: ""

            val masterStaff = staffMasterMap[rawEmpId]
                ?: staffMasterMap.values.find {
                    it.id.equals(rawEmpId, ignoreCase = true) ||
                        (docName.isNotBlank() && it.name.equals(docName, ignoreCase = true)) ||
                        (docEmail.isNotBlank() && it.email.equals(docEmail, ignoreCase = true))
                }

            val staffId = masterStaff?.id ?: rawEmpId
            val staffName = masterStaff?.name ?: docName.ifBlank { docEmail.substringBefore("@").ifBlank { staffId } }
            val staffEmail = masterStaff?.email?.ifBlank { docEmail } ?: docEmail

            val punchTime = doc.epochMillis("punch_time")
                ?: doc.epochMillis("punchTime")
                ?: doc.epochMillis("checkIn")
                ?: doc.epochMillis("timestamp")
                ?: 0L

            val nowMillis = System.currentTimeMillis()
            if (punchTime > nowMillis + 86_400_000L) {
                return null
            }

            val rawDate = doc.anyString("date")
                ?: doc.anyString("dateKey")
                ?: doc.anyString("day")
                ?: doc.anyString("attendanceDate")
                ?: doc.anyString("punch_time_local")
                ?: rawDocId

            val dateKey = if (punchTime > 0) {
                SimpleDateFormat("yyyy_MM_dd", Locale.getDefault()).format(Date(punchTime))
            } else {
                parseAnyDateToKey(rawDate)
            }

            val uniqueId = when {
                docPath.isNotBlank() && staffId.isNotBlank() -> "${docPath}_${staffId}_${dateKey}"
                docPath.isNotBlank() -> "${docPath}_${rawDocId}_${dateKey}"
                staffId.isNotBlank() && staffId != rawDocId -> "${rawDocId}_${staffId}_${dateKey}"
                else -> "${rawDocId}_${staffEmail.ifBlank { staffName }}_${dateKey}"
            }

            val lastActive = punchTime
                .takeIf { it > 0 }
                ?: doc.epochMillis("last_active")
                ?: doc.epochMillis("timestamp")
                ?: doc.epochMillis("time")
                ?: doc.epochMillis("checkIn")
                ?: doc.anyLong("last_active")
                ?: doc.anyLong("ts")
                ?: 0L

            val punchKind = doc.anyLong("punch")
            val isCheckOut = punchKind == 1L || punchKind == 3L || punchKind == 5L

            val inTime = doc.anyString("inTime")
                ?: doc.anyString("checkIn")
                ?: doc.anyString("timeIn")
                ?: if (!isCheckOut && lastActive > 0) SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(lastActive)) else ""

            val outTime = doc.anyString("outTime")
                ?: doc.anyString("checkOut")
                ?: doc.anyString("timeOut")
                ?: if (isCheckOut && lastActive > 0) SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(lastActive)) else ""

            val status = doc.anyString("status")
                ?: doc.anyString("attendanceStatus")
                ?: "Present"

            val remarks = doc.anyString("remarks")
                ?: doc.anyString("note")
                ?: doc.anyString("description")
                ?: ""

            val locationName = doc.anyString("location")
                ?: doc.anyString("locationName")
                ?: doc.anyString("place")
                ?: ""

            val lat = doc.anyDouble("latitude") ?: doc.anyDouble("lat") ?: 0.0
            val lon = doc.anyDouble("longitude") ?: doc.anyDouble("lon") ?: doc.anyDouble("lng") ?: 0.0

            val deviceName = doc.anyString("deviceName") ?: doc.anyString("device").orEmpty()
            val appVersion = doc.anyString("appVersion").orEmpty()
            val searchCount = doc.anyLong("search_count") ?: doc.anyLong("searchCount") ?: 0L
            val totalClicks = doc.anyLong("total_clicks") ?: doc.anyLong("totalClicks") ?: 0L

            CachedRecord(
                id = uniqueId,
                staffId = staffId,
                staffName = staffName,
                staffEmail = staffEmail,
                dateKey = dateKey,
                lastActive = lastActive,
                inTime = inTime,
                outTime = outTime,
                status = status,
                remarks = remarks,
                locationName = locationName,
                latitude = lat,
                longitude = lon,
                deviceName = deviceName,
                appVersion = appVersion,
                searchCount = searchCount,
                totalClicks = totalClicks
            )
        } catch (e: Exception) {
            null
        }
    }
}
