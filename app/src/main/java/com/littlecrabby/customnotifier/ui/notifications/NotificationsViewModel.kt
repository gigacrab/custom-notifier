package com.littlecrabby.customnotifier.ui.notifications

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel

class NotificationsViewModel : ViewModel() {
    val inputTextLiveData = MutableLiveData<String>()

}