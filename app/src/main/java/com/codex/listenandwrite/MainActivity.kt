package com.codex.listenandwrite

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.codex.listenandwrite.ui.components.UpdateDialog
import com.codex.listenandwrite.ui.navigation.AppNavGraph
import com.codex.listenandwrite.ui.theme.ListenAndWriteTheme
import com.codex.listenandwrite.update.UpdateCheckResult
import com.codex.listenandwrite.update.UpdateInfo

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val appContainer = (application as ListenAndWriteApp).container

        setContent {
            ListenAndWriteTheme {
                var availableUpdate by remember { mutableStateOf<UpdateInfo?>(null) }

                LaunchedEffect(Unit) {
                    val result = appContainer.updateManager.checkForUpdate()
                    if (result is UpdateCheckResult.UpdateAvailable) {
                        availableUpdate = result.info
                    }
                }

                AppNavGraph(container = appContainer)

                availableUpdate?.let { info ->
                    UpdateDialog(
                        updateInfo = info,
                        updateManager = appContainer.updateManager,
                        onDismiss = { availableUpdate = null }
                    )
                }
            }
        }
    }
}
