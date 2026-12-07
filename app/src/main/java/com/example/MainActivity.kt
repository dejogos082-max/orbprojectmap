package com.example

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.MapHudOverlay
import com.example.ui.MapViewModel
import com.example.ui.WorldMapCanvas
import com.example.ui.theme.OrbeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        setContent {
            OrbeTheme {
                OrbeApp()
            }
        }
    }
}

@Composable
private fun OrbeApp(viewModel: MapViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Box(modifier = Modifier.fillMaxSize()) {
        WorldMapCanvas(
            document = uiState.document,
            selectedCountryId = uiState.selectedCountry?.id,
            flyToRequest = uiState.flyToRequest,
            resetViewToken = uiState.resetViewToken,
            zoomStepRequest = uiState.zoomStepRequest,
            onMapTapped = viewModel::onMapTapped,
            onGeoMoved = viewModel::onGeoMoved
        )

        MapHudOverlay(
            uiState = uiState,
            onSearchQueryChanged = viewModel::onSearchQueryChanged,
            onSearchResultPicked = viewModel::onSearchResultPicked,
            onWorldReset = viewModel::onWorldReset,
            onZoomIn = viewModel::onZoomIn,
            onZoomOut = viewModel::onZoomOut,
            onCloseCard = viewModel::onClearSelection
        )
    }
}
