package com.littlecrabby.customnotifier

import android.content.Intent
import android.widget.RemoteViewsService

class MarkdownRemoteViewsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return MarkdownRemoteViewsFactory(applicationContext)
    }
}


