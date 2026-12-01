package ch.rolfwalker.shiftplanner.notify

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.rolfwalker.shiftplanner.ShiftplannerApp
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.ui.colorOf
import ch.rolfwalker.shiftplanner.ui.readableForeground
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Full-screen alarm (AlarmKit's alarm UI on iOS): shows over the lock screen and turns the screen on. Only «Stopp» –
 * the iOS alarms have no snooze button either.
 */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ShiftplannerApp.ensureInit(this)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { AlarmScreen(onStop = { Ringer.stop(this); finish() }, onGone = { finish() }) }
    }
}

@Composable
private fun AlarmScreen(onStop: () -> Unit, onGone: () -> Unit) {
    val title = Ringer.ringing
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalDateTime.now(); delay(1_000) } }
    // Stopped from the notification or timed out: close the screen.
    LaunchedEffect(title) { if (title == null) { delay(300); onGone() } }
    BackHandler { /* the alarm is only turned off with «Stopp» */ }
    val accent = colorOf(Ringer.color)
    Box(Modifier.fillMaxSize().background(Color(0xFF101014)).safeDrawingPadding().padding(24.dp)) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(96.dp).background(accent, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Alarm, null, tint = accent.readableForeground, modifier = Modifier.size(52.dp))
            }
            Spacer(Modifier.height(32.dp))
            Text(Fmt.time(now), color = Color.White, fontSize = 76.sp, fontWeight = FontWeight.Light)
            Text(Fmt.weekdayDate(LocalDate.now(), wide = true), color = Color.White.copy(alpha = 0.7f), fontSize = 18.sp)
            Spacer(Modifier.height(28.dp))
            Text(title ?: "", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
        Button(
            onClick = onStop,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(64.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = accent.readableForeground),
        ) { Text(stopLabel(), fontSize = 22.sp, fontWeight = FontWeight.SemiBold) }
    }
}
