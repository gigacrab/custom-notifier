package com.littlecrabby.customnotifier.ui.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.littlecrabby.customnotifier.MainActivity.Companion.sharedPreferences
import com.littlecrabby.customnotifier.R
import com.littlecrabby.customnotifier.databinding.FragmentNotificationsBinding


class NotificationsFragment : Fragment() {

    private lateinit var builder: NotificationCompat.Builder
    private lateinit var permissions: Array<String>
    private lateinit var CHANNEL_ID: String
    private var _binding: FragmentNotificationsBinding? = null

    // This property is only valid between onCreateView and
    // onDestroyView.
    private val binding get() = _binding!!

    companion object {
        var currentId: Int = 0
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val notificationsViewModel =
            ViewModelProvider(this)[NotificationsViewModel::class.java]

        _binding = FragmentNotificationsBinding.inflate(inflater, container, false)
        val root: View = binding.root
        val textView: TextView = binding.textNotifications
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val postNotifications = "POST_NOTIFICATIONS"
        permissions = arrayOf(postNotifications)
        CHANNEL_ID = "Channel_01"

        createNotificationChannel()

        val intent = Intent(requireContext(), NotificationsFragment::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent: PendingIntent =
            PendingIntent.getActivity(requireContext(), 0, intent, PendingIntent.FLAG_IMMUTABLE)

        builder = NotificationCompat.Builder(requireContext(), CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notifications_black_24dp)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            // Set the intent that fires when the user taps the notification.
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        modifyHeader(view)

        view.findViewById<Button>(R.id.submit_button).setOnClickListener {
            val title = view.findViewById<EditText>(R.id.noti_title_input).text.toString()
            val desc = view.findViewById<EditText>(R.id.noti_desc_input).text.toString()
            setNotification(title, desc)
            modifyHeader(view)
        }

        view.findViewById<Button>(R.id.new_button).setOnClickListener() {
            currentId = 0
            modifyHeader(view)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun modifyHeader(view: View) {
        if (currentId == 0) {
            currentId = sharedPreferences.all.size + 1
        }
        var currentTitle = ""
        var currentDesc = ""
        val stringSet: Set<String>? = sharedPreferences.getStringSet(currentId.toString(), null)
        val headerText = view.findViewById<TextView>(R.id.text_notifications)
        val inputTitle = view.findViewById<EditText>(R.id.noti_title_input)
        val inputDesc = view.findViewById<EditText>(R.id.noti_desc_input)
        if (stringSet != null) {
            for (string in stringSet) {
                if (string.isNotEmpty()) {
                    if (string[0] == 'T') {
                        currentTitle = string.substring(1, string.length)
                    } else if (string[0] == 'D') {
                        currentDesc = string.substring(1, string.length)
                    }
                }
            }
            headerText.text = "currently editing id: $currentId, title: $currentTitle"
            inputTitle.setText(currentTitle)
            inputDesc.setText(currentDesc)

        } else {
            headerText.text = "currently editing id: $currentId, new notification!"
            inputTitle.setText("")
            inputDesc.setText("")
        }
    }

    private fun createNotificationChannel() {
        // Create the NotificationChannel, but only on API 26+ because
        // the NotificationChannel class is not in the Support Library.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = getString(R.string.channel_name)
            val descriptionText = getString(R.string.channel_description)
            val importance = NotificationManager.IMPORTANCE_DEFAULT
            val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                description = descriptionText
            }
            // Register the channel with the system.
            val notificationManager: NotificationManager =
                requireActivity().getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun setNotification(title: String, desc: String, inputId: Int = 0) {
        val id: Int = if (inputId != 0) {
            inputId
        } else if (currentId != 0){
            currentId
        } else {
            sharedPreferences.all.size + 1
        }
        val editor = sharedPreferences.edit()
        builder
            .setContentTitle(title)
            .setContentText(desc)
            .setOnlyAlertOnce(true)
        with(NotificationManagerCompat.from(requireContext())) {
            if (ActivityCompat.checkSelfPermission(
                    requireContext(),
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    singlePermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                return@with
            }
            val notificationDetails = mutableSetOf("T$title", "D$desc")
            editor.putStringSet((id).toString(), notificationDetails)
            editor.apply()
            Log.d("SharedPreferences All", sharedPreferences.all.toString())
            Log.d("SharedPreferences Current ID", id.toString())
            notify(id, builder.build())
        }
    }

    private val multiplePermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissionMap ->
            if (permissionMap.all { it.value }) {
                Toast.makeText(requireContext(), "Permissions granted", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(requireContext(), "Permissions not granted!", Toast.LENGTH_SHORT).show()
            }
        }

    private val singlePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                Toast.makeText(requireContext(), "Permission granted. Kindly press the button again", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(requireContext(), "Permission not granted!", Toast.LENGTH_SHORT).show()
            }
        }
}