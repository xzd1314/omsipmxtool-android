// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import top.xzd1314.omsimod.ui.theme.OmsimodTheme

class MainActivity : ComponentActivity() {

    private val viewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OmsimodTheme(dynamicColor = viewModel.state.dynamicColor) {
                OmsimodApp(viewModel)
            }
        }
    }
}