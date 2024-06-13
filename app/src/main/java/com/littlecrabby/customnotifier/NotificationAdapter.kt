package com.littlecrabby.customnotifier

import android.app.NotificationManager
import android.content.Context
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContentProviderCompat.requireContext
import androidx.navigation.findNavController
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import com.littlecrabby.customnotifier.MainActivity.Companion.sharedPreferences
import com.littlecrabby.customnotifier.ui.dashboard.DashboardFragmentDirections
import com.littlecrabby.customnotifier.ui.notifications.NotificationsFragment

class NotificationAdapter(private val dataSet: MutableList<MyData>) :
    RecyclerView.Adapter<NotificationAdapter.ViewHolder>() {

    // ViewHolder class to hold references to the views
    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val titleTextView: TextView = view.findViewById(R.id.titleTextView)
        val descriptionTextView: TextView = view.findViewById(R.id.descriptionTextView)
        val deleteButton: ImageButton = view.findViewById(R.id.delete_notification_button)
    }

    // Inflate the custom CardView layout and create a new ViewHolder instance
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.notification_card, parent, false)  // Inflate custom_cardview.xml here
        return ViewHolder(view)
    }

    // Bind the data to the views
    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = dataSet[position]
        holder.titleTextView.text = item.title
        holder.descriptionTextView.text = item.description

        holder.itemView.setOnClickListener() {
            updateNotification(holder.itemView, item.id)
        }

        holder.deleteButton.setOnClickListener() {
            deleteNotification(holder.itemView, item.id)
        }
    }

    // Return the total number of items in the data set
    override fun getItemCount() = dataSet.size
    private fun updateNotification(view: View, id: Int) {
        NotificationsFragment.currentId = id
        val action = DashboardFragmentDirections.actionNavigationDashboardToNavigationNotification(id)
        view.findNavController().navigate(action)
    }

    private fun deleteNotification(view: View, id: Int) {
        val notificationManager = view.context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(id)
        val editor = view.context.getSharedPreferences("NotificationList", Context.MODE_PRIVATE).edit()
        editor.remove(id.toString())
        editor.apply()
        val iterator = dataSet.iterator()
        while (iterator.hasNext()) {
            val item = iterator.next()
            if (item.id == id) {
                iterator.remove()
                break
            }
        }
        notifyDataSetChanged()
    }
}