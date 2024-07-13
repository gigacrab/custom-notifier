package com.littlecrabby.customnotifier

import android.Manifest
import android.app.Notification
import android.app.Notification.Action
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.widget.ImageButton
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.navigation.NavController
import androidx.navigation.findNavController
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.setupActionBarWithNavController
import androidx.navigation.ui.setupWithNavController
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.littlecrabby.customnotifier.databinding.ActivityMainBinding
import com.littlecrabby.customnotifier.ui.settings.SettingsFragment
import com.littlecrabby.customnotifier.ui.dashboard.DashboardFragmentDirections
import com.littlecrabby.customnotifier.ui.home.HomeFragmentDirections
import com.littlecrabby.customnotifier.ui.notifications.NotificationsFragment
import java.io.File


class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var navController: NavController
    companion object {
        lateinit var sharedPreferences: SharedPreferences
        fun infoDisplay(context: Context, title: String, msg: String) {
            val builder: AlertDialog.Builder = AlertDialog.Builder(context)
            builder
                .setMessage(msg)
                .setTitle(title)
                .setNegativeButton("OK") { dialog, which ->
                    // Cancels the dialog
                }
            val dialog: AlertDialog = builder.create()
            dialog.show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dexOutputDir: File = codeCacheDir
        dexOutputDir.setReadOnly()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)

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
        findViewById<ImageButton>(R.id.info_button).setOnClickListener() {
            val currentFragment = supportFragmentManager.fragments.last()?.childFragmentManager?.fragments?.get(0)
            if (currentFragment != null) {
                val currentFragmentStr = currentFragment.javaClass.simpleName
                if (currentFragmentStr == "NotificationsFragment") {
                    infoDisplay(this, "Notifications",
                        """
                        Page to Post Notifications!
                        
                        "NEW" Button - Press to start editing a new Notification!
                        
                        "SAVE" Button - Saves title and description of current Notification but does not post it.
                        
                        "POST" Button - Posts/Updates and Saves current Notification.
                        
                        You may "Edit Title/Description", "Delete" within the action buttons of the notification.
                        
                        NOTE: "Delete" and swiping the notifications are different, "Delete" permanently deletes the notification from the database and cannot be instantiated again!
                        """.trimIndent())
                } else if (currentFragmentStr == "DashboardFragment") {
                    infoDisplay(this, "Dashboard",
                        """
                        Where all your created Notifications are displayed!
                        
                        "CLEAR" Button - removes all saved Notifications.
                        
                        "X" Button - removes the selected Notification.
                        
                        NOTE: You may tap on the saved Notifications if you wish to edit them.
                        """.trimIndent())
                } else if (currentFragmentStr == "HomeFragment") {
                    infoDisplay(this, "Home",
                        """
                        a cozy place, hehe :3
                        """.trimIndent())
                } else if (currentFragmentStr == "SettingsFragment") {
                    infoDisplay(this, "Settings",
                        """
                        Yay, settings..
                        """.trimIndent())
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        val inflater: MenuInflater = menuInflater
        inflater.inflate(R.menu.options_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        // Handle item selection.
        return when (item.itemId) {
            R.id.settings_button -> {
                navToSettings()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun navToSettings() {
        val currentFragment = supportFragmentManager.fragments.last()?.childFragmentManager?.fragments?.get(0)
        if (currentFragment != null) {
            val currentFragmentStr = currentFragment.javaClass.simpleName
            if (currentFragmentStr == "HomeFragment") {
                navController.navigate(R.id.action_navigation_home_to_navigation_settings)
            } else if (currentFragmentStr == "NotificationsFragment") {
                navController.navigate(R.id.action_navigation_notification_to_navigation_settings)
            } else if (currentFragmentStr == "DashboardFragment") {
                navController.navigate(R.id.action_navigation_dashboard_to_navigation_settings)
            }
        }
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