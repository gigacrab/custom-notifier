package com.littlecrabby.customnotifier.ui.dashboard

import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.littlecrabby.customnotifier.MainActivity.Companion.sharedPreferences
import com.littlecrabby.customnotifier.MyData
import com.littlecrabby.customnotifier.NotificationAdapter
import com.littlecrabby.customnotifier.R
import com.littlecrabby.customnotifier.databinding.FragmentDashboardBinding


class DashboardFragment : Fragment() {

private var _binding: FragmentDashboardBinding? = null
    // This property is only valid between onCreateView and
    // onDestroyView.
    private val binding get() = _binding!!

    companion object {
        /*fun refreshView(dataSet: MutableList<MyData>) {
            val recyclerView = requireView().findViewById<RecyclerView>(R.id.recyclerView)
            val adapter = NotificationAdapter(dataSet)
            recyclerView.adapter = adapter
        }*/
    }

    override fun onCreateView(

    inflater: LayoutInflater,
    container: ViewGroup?,
    savedInstanceState: Bundle?
    ): View {
    val dashboardViewModel =
        ViewModelProvider(this).get(DashboardViewModel::class.java)

    _binding = FragmentDashboardBinding.inflate(inflater, container, false)
    val root: View = binding.root

    val textView: TextView = binding.textDashboard
    dashboardViewModel.text.observe(viewLifecycleOwner) {
        textView.text = it
    }
    return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
    super.onViewCreated(view, savedInstanceState)
        Log.d("SharedPreferences All", requireContext().getSharedPreferences("NotificationList", Context.MODE_PRIVATE).all.toString())
        createCards(view)
        view.findViewById<Button>(R.id.clear_button).setOnClickListener() {
            clearAll(view)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun clearAll(view: View) {
        val notificationManager = requireContext().getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancelAll()
        val editor = requireContext().getSharedPreferences("NotificationList", Context.MODE_PRIVATE).edit()
        editor.clear()
        editor.apply()
        val recyclerView = view.findViewById<RecyclerView>(R.id.recyclerView)
        recyclerView.adapter = null
    }

    private fun createCards(view: View) {
        val pref = requireContext().getSharedPreferences("NotificationList", Context.MODE_PRIVATE)
        val dataSet = mutableListOf<MyData>()
        var title = ""
        var desc = ""
        val recyclerView = view.findViewById<RecyclerView>(R.id.recyclerView)
        val layoutManager = GridLayoutManager(requireContext(), 2) // 2 columns for grid layout
        recyclerView.layoutManager = layoutManager
        val idStringList: List<String> = pref.all.keys.toList()
        val idIntList: List<Int> = idStringList.map { it.toInt() }
        val idIntMutableList: MutableList<Int> = idIntList.toMutableList()
        idIntMutableList.sort()
        for (i in idIntMutableList) {
            val stringSet: Set<String>? = pref.getStringSet(i.toString(), null)
            if (stringSet != null) {
                for (string in stringSet) {
                    if (string.isNotEmpty()) {
                        if (string[0] == 'T') {
                            title = string.substring(1, string.length)
                        } else if (string[0] == 'D') {
                            desc = string.substring(1, string.length)
                        }
                    }

                }
            }
            dataSet.add(MyData(title, desc, i))
        }
        val adapter = NotificationAdapter(dataSet)
        recyclerView.adapter = adapter
    }
}