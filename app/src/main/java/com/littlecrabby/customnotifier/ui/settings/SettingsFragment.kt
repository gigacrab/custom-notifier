package com.littlecrabby.customnotifier.ui.settings

import android.os.Bundle
import androidx.preference.PreferenceFragmentCompat
import com.littlecrabby.customnotifier.R

class SettingsFragment : PreferenceFragmentCompat() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences, rootKey)
    }

}