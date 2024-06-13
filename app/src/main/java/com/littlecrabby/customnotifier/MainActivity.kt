package com.littlecrabby.customnotifier

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContentProviderCompat.requireContext
import androidx.navigation.NavController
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

        val PREFERENCES = "NotificationList"
        sharedPreferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setMainNotification()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        val pressId = intent.getIntExtra("NotificationId", -1)
        if (pressId != -1) {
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

    @RequiresApi(Build.VERSION_CODES.S)
    fun setMainNotification() {
        val id = 0
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra("NotificationId", id)
        }
        val pendingIntent: PendingIntent =
            PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)

        val dismissIntent = Intent(this, DismissReceiver::class.java).apply {
            putExtra("NotificationId", id)
        }
        val dismissPendingIntent: PendingIntent =
            PendingIntent.getBroadcast(this, 0, dismissIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)

        val builder = NotificationCompat.Builder(this, NotificationsFragment.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_customnotifier_black)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentTitle("Tap to Create a Notification!")
            .setContentIntent(pendingIntent)
            .setDeleteIntent(dismissPendingIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
        val context = this
        with(NotificationManagerCompat.from(this)) {
            if (ActivityCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                val warning = Toast.makeText(context, "Post Notification permission not granted!", Toast.LENGTH_SHORT)
                warning.show()
                return@with
            }
            notify(id, builder.build())
        }
    }
}