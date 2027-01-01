package com.sacvarg.leantrack

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sacvarg.leantrack.ui.AppViewModel
import com.sacvarg.leantrack.ui.navigation.LeanTrackRoot
import com.sacvarg.leantrack.ui.theme.LeanTrackTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as LeanTrackApp).container
        setContent {
            val vm: AppViewModel = viewModel(factory = AppViewModel.factory(container))
            val settings by vm.settings.collectAsStateWithLifecycle()
            LeanTrackTheme(themeMode = settings.themeMode) {
                LeanTrackRoot(vm)
            }
        }
    }
}
