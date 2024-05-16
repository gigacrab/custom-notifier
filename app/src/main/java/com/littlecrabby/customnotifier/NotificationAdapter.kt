package com.littlecrabby.customnotifier

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.navigation.findNavController
import androidx.recyclerview.widget.RecyclerView
import com.littlecrabby.customnotifier.ui.home.HomeFragment
import com.littlecrabby.customnotifier.ui.notifications.NotificationsFragment

class NotificationAdapter(private val dataSet: List<MyData>) :
    RecyclerView.Adapter<NotificationAdapter.ViewHolder>() {

    // ViewHolder class to hold references to the views
    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val titleTextView: TextView = view.findViewById(R.id.titleTextView)
        val descriptionTextView: TextView = view.findViewById(R.id.descriptionTextView)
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
    }

    // Return the total number of items in the data set
    override fun getItemCount() = dataSet.size

    private fun updateNotification(view: View, id: Int) {
        val msg = Toast.makeText(view.context, "the item's id is $id", Toast.LENGTH_SHORT)
        msg.show()
        HomeFragment.currentId = id
        view.findNavController().navigate(R.id.action_navigation_dashboard_to_navigation_home)
    }
}