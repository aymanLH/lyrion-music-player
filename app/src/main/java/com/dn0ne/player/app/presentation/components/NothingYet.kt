package com.dn0ne.player.app.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Image
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.dn0ne.player.R

@Composable
fun NothingYet(
    modifier: Modifier = Modifier,
    iconSize: androidx.compose.ui.unit.Dp = 100.dp
) {
    val visibilityState = remember { MutableTransitionState(false) }
    visibilityState.targetState = true

    AnimatedVisibility(
        visibleState = visibilityState,
        enter = fadeIn(
            animationSpec = tween(
                durationMillis = 300,
                delayMillis = 300
            )
        )
    ) {

        Column(
            modifier = modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            val context = LocalContext.current

            Box(modifier = Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(iconSize),
                )
            }

            Text(
                text = context.resources.getString(R.string.nothing_yet),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
