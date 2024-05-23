package com.littlecrabby.customnotifier

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.navigation.NavController
import androidx.navigation.NavDirections
import androidx.navigation.findNavController
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.setupActionBarWithNavController
import androidx.navigation.ui.setupWithNavController
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.littlecrabby.customnotifier.databinding.ActivityMainBinding
import com.littlecrabby.customnotifier.ui.dashboard.DashboardFragmentDirections
import com.littlecrabby.customnotifier.ui.home.HomeFragmentDirections
import com.littlecrabby.customnotifier.ui.notifications.NotificationsFragment
import java.io.File


class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var navController: NavController
    companion object {
        lateinit var sharedPreferences: SharedPreferences
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dexOutputDir: File = codeCacheDir
        dexOutputDir.setReadOnly()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val navView: BottomNavigationView = binding.navView

        val MyPREFERENCES = "MyPrefs"
        sharedPreferences = getSharedPreferences(MyPREFERENCES, MODE_PRIVATE)
        navController = findNavController(R.id.nav_host_fragment_activity_main)
        navController.addOnDestinationChangedListener { controller, destination, arguments ->
            Log.d("NavigationLogger", "Navigated to ${destination.label}")
        }
        // Passing each menu ID as a set of Ids because each
        // menu should be considered as top level destinations.
        val appBarConfiguration = AppBarConfiguration(
            setOf(
                R.id.navigation_notification, R.id.navigation_dashboard, R.id.navigation_home
            )
        )
        setupActionBarWithNavController(navController, appBarConfiguration)
        navView.setupWithNavController(navController)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        val pressId = intent.getIntExtra("NotificationId", 0)
        if (pressId != 0) {
            NotificationsFragment.currentId = pressId
            val currentFragment = supportFragmentManager.fragments.last()?.childFragmentManager?.fragments?.get(0)
            if (currentFragment != null) {
                val currentFragmentStr = currentFragment.javaClass.simpleName
                if (currentFragmentStr != "NotificationFragment") {
                    if (currentFragmentStr == "HomeFragment") {
                        val action = HomeFragmentDirections.actionNavigationHomeToNavigationNotification(0)
                        navController.navigate(action)
                    } else if (currentFragmentStr == "DashboardFragment"){
                        val action = DashboardFragmentDirections.actionNavigationDashboardToNavigationNotification(0)
                        navController.navigate(action)
                    }
                }
            }
        }
    }
}