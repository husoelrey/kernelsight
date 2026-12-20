package dev.husoelrey.kernelsight

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.husoelrey.kernelsight.ui.KernelSightApp
import dev.husoelrey.kernelsight.ui.KernelSightViewModel
import dev.husoelrey.kernelsight.ui.theme.KernelSightTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: KernelSightViewModel = viewModel()
            val themeMode by vm.themeMode.collectAsStateWithLifecycle()
            val dynamicColor by vm.dynamicColor.collectAsStateWithLifecycle()

            KernelSightTheme(
                themeMode = themeMode,
                dynamicColor = dynamicColor
            ) {
                KernelSightApp(vm = vm)
            }
        }
    }
}
