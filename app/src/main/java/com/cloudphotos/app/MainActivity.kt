package com.cloudphotos.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.cloudphotos.app.ui.AppRoot
import com.cloudphotos.app.ui.CloudPhotosTheme
import com.cloudphotos.app.ui.MainViewModel

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { CloudPhotosTheme { AppRoot(vm) } }
    }
}
