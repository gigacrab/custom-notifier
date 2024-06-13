package com.littlecrabby.customnotifier.ui.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.Intent.ACTION_DELETE
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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
import androidx.annotation.RequiresApi
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.littlecrabby.customnotifier.DeleteReceiver
import com.littlecrabby.customnotifier.EditReceiver
import com.littlecrabby.customnotifier.MainActivity
import com.littlecrabby.customnotifier.MainActivity.Companion.sharedPreferences
import com.littlecrabby.customnotifier.R
import com.littlecrabby.customnotifier.databinding.FragmentNotificationsBinding

class NotificationsFragment : Fragment() {

    private lateinit var builder: NotificationCompat.Builder
    private lateinit var permissions: Array<String>
    private lateinit var CHANNEL_ID: String
    private lateinit var bitmap: BitmapFactory
    private var _binding: FragmentNotificationsBinding? = null

    // This property is only valid between onCreateView and
    // onDestroyView.
    private val binding get() = _binding!!

    companion object {
        var currentId: Int = 0
        const val KEY_TEXT_TITLE = "key_text_title"
        const val KEY_TEXT_DESC = "key_text_desc"
        var CHANNEL_ID = "Channel_01"
    }

    //val args: NotificationsFragmentArgs by navArgs()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val notificationsViewModel =
            ViewModelProvider(this)[NotificationsViewModel::class.java]

        _binding = FragmentNotificationsBinding.inflate(inflater, container, false)
        val root: View = binding.root
        return root
    }

    @RequiresApi(Build.VERSION_CODES.S)
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val postNotifications = "POST_NOTIFICATIONS"
        permissions = arrayOf(postNotifications)
        CHANNEL_ID = "Channel_01"

        //val pressId = requireActivity().intent?.getIntExtra("NotificationId", 0)?:0
        //if(pressId != 0) currentId = pressId

        createNotificationChannel()

        builder = NotificationCompat.Builder(requireContext(), CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_customnotifier_black)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            // Set the intent that fires when the user taps the notification.
            //.setAutoCancel(true)

        //if (args.incomingId != 0) currentId = args.incomingId
        modifyHeader(view)

        view.findViewById<Button>(R.id.post_button).setOnClickListener {
            val title = view.findViewById<EditText>(R.id.noti_title_input).text.toString()
            val desc = view.findViewById<EditText>(R.id.noti_desc_input).text.toString()
            if (title.isNotEmpty()) {
                setNotification(title, desc)
                modifyHeader(view)
            } else {
                val titleEmpty = Toast.makeText(requireContext(), "Title must not be left empty!", Toast.LENGTH_SHORT)
                titleEmpty.show()
            }
        }

        view.findViewById<Button>(R.id.new_button).setOnClickListener() {
            currentId = 0
            modifyHeader(view)
        }

        view.findViewById<Button>(R.id.icon_button).setOnClickListener() {

        }

        view.findViewById<Button>(R.id.save_button).setOnClickListener() {
            val title = view.findViewById<EditText>(R.id.noti_title_input).text.toString()
            val desc = view.findViewById<EditText>(R.id.noti_desc_input).text.toString()
            if (title.isNotEmpty()) {
                saveNotification(title, desc)
                modifyHeader(view)
            } else {
                val titleEmpty = Toast.makeText(requireContext(), "Title must not be left empty!", Toast.LENGTH_SHORT)
                titleEmpty.show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        modifyHeader(requireView())
    }

    override fun onStart() {
        super.onStart()
        modifyHeader(requireView())
    }

    override fun onPause() {
        super.onPause()
        currentId = 0
    }

    override fun onStop() {
        super.onStop()
        currentId = 0
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    fun modifyHeader(view: View) {
        if (currentId == 0) {
            val idStringList: List<String> = sharedPreferences.all.keys.toList()
            val idIntList: List<Int> = idStringList.map { it.toInt() }
            val idIntMutableList: MutableList<Int> = idIntList.toMutableList()
            currentId = (idIntMutableList.maxOrNull()?:0) + 1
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

    private fun saveNotification(title: String, desc: String) {
        val id: Int
        if (currentId != 0){
            id = currentId
        } else {
            val idStringList: List<String> = sharedPreferences.all.keys.toList()
            val idIntList: List<Int> = idStringList.map { it.toInt() }
            val idIntMutableList: MutableList<Int> = idIntList.toMutableList()
            id = (idIntMutableList.maxOrNull()?:0) + 1
        }
        val editor = sharedPreferences.edit()
        val notificationDetails = mutableSetOf("T$title", "D$desc")
        editor.putStringSet(id.toString(), notificationDetails)
        editor.apply()
        val notice = Toast.makeText(requireContext(), "Notification titled $title saved!", Toast.LENGTH_SHORT)
        notice.show()
    }

    private fun getEditIntent(notificationId: Int, notificationTitle: String, notificationDesc: String): Intent {
        return Intent(requireContext(), EditReceiver::class.java).apply {
            putExtra("NotificationId", notificationId)
            putExtra("NotificationTitle", notificationTitle)
            putExtra("NotificationDesc", notificationDesc)
        }
    }
    @RequiresApi(Build.VERSION_CODES.S)
    private fun setNotification(title: String, desc: String, inputId: Int = 0) {
        val id: Int
        if (inputId != 0) {
            id = inputId
        } else if (currentId != 0){
            id = currentId
        } else {
            val idStringList: List<String> = sharedPreferences.all.keys.toList()
            val idIntList: List<Int> = idStringList.map { it.toInt() }
            val idIntMutableList: MutableList<Int> = idIntList.toMutableList()
            id = (idIntMutableList.maxOrNull()?:0) + 1
        }
        val editor = sharedPreferences.edit()

        val deleteLabel = "Delete"
        val deleteIntent = Intent(context, DeleteReceiver::class.java).apply {
            putExtra("NotificationId", id)
        }
        val deletePendingIntent: PendingIntent =
            PendingIntent.getBroadcast(context, 0, deleteIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val deleteAction: NotificationCompat.Action = NotificationCompat.Action.Builder(R.drawable.ic_home_black_24dp, deleteLabel, deletePendingIntent)
            .build()

        val editTitleLabel = "Edit Title"
        val remoteTitleInput: RemoteInput = RemoteInput.Builder(NotificationsFragment.KEY_TEXT_TITLE).run {
            setLabel(editTitleLabel)
            build()
        }
        val editTitlePendingIntent: PendingIntent =
            PendingIntent.getBroadcast(context, id, getEditIntent(id, title, desc), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val titleAction: NotificationCompat.Action = NotificationCompat.Action.Builder(R.drawable.ic_home_black_24dp, editTitleLabel, editTitlePendingIntent)
            .addRemoteInput(remoteTitleInput)
            .build()

        val editDescLabel = "Edit Desc"
        val remoteDescInput: RemoteInput = RemoteInput.Builder(NotificationsFragment.KEY_TEXT_DESC).run {
            setLabel(editDescLabel)
            build()
        }
        val editDescPendingIntent: PendingIntent =
            PendingIntent.getBroadcast(context, id, getEditIntent(id, title, desc), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val descAction: NotificationCompat.Action = NotificationCompat.Action.Builder(R.drawable.ic_home_black_24dp, editDescLabel, editDescPendingIntent)
            .addRemoteInput(remoteDescInput)
            .build()

        val intent = Intent(requireContext(), MainActivity::class.java).apply {
            putExtra("NotificationId", id)
            //editor.putInt("0", id).apply()
        }
        val pendingIntent: PendingIntent =
            PendingIntent.getActivity(requireContext(), 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        builder
            .setContentTitle(title)
            .setContentText(desc)
            .setStyle(NotificationCompat.BigTextStyle().bigText(desc))
            .setContentIntent(pendingIntent)
            .setOnlyAlertOnce(true)
            .addAction(titleAction)
            .addAction(descAction)
            .addAction(deleteAction)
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
            editor.putStringSet(id.toString(), notificationDetails)
            editor.apply()
            Log.d("SharedPreferences All", sharedPreferences.all.toString())
            Log.d("SharedPreferences Current ID", id.toString())
            notify(id, builder.build())
        }
    }

    private fun loadImage(context: Context, imageUri: Uri): Bitmap? {
        return try {
            context.contentResolver.openInputStream(imageUri)?.use { inputStream ->
                BitmapFactory.decodeStream(inputStream)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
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