package com.example.pricelist

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth

class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash) // Optional splash layout with logo

        // Wait briefly (e.g. 800ms) then transition to home (if signed in) or login
        Handler(Looper.getMainLooper()).postDelayed({
            val target = if (FirebaseAuth.getInstance().currentUser != null) {
                HomeActivity::class.java
            } else {
                MainActivity::class.java
            }
            val intent = Intent(this, target)
            startActivity(intent)
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            finish()
        }, 800)
    }
}
