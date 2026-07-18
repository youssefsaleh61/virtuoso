package com.example.virtuoso

import android.os.Bundle
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.virtuoso.ui.theme.VirtuosoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VirtuosoTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    StylusOmniDebugger(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

data class OmniLogFrame(val id: Long, val details: List<String>, val isHistorical: Boolean, val label: String)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun StylusOmniDebugger(modifier: Modifier = Modifier) {
    var idCounter by remember { mutableLongStateOf(0L) }
    var frameLogs by remember { mutableStateOf(listOf<OmniLogFrame>()) }

    // IP Address State
    var serverIp by remember { mutableStateOf("192.168.100.191") }

    // Thread-safe Channel acting as our pipeline buffer between UI and Network threads
    val messageChannel = remember { Channel<String>(Channel.UNLIMITED) }

    // Dedicated background pipeline. It restarts cleanly if the user changes the IP address.
    LaunchedEffect(serverIp) {
        launch(Dispatchers.IO) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                val address = InetAddress.getByName(serverIp)

                // This loop spins infinitely on a background thread without pausing the UI
                while (isActive) {
                    // Suspends here automatically if the queue channel is empty
                    val message = messageChannel.receive()

                    val bytes = message.toByteArray(Charsets.UTF_8)
                    val packet = DatagramPacket(bytes, bytes.size, address, 8080)
                    socket.send(packet)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                socket?.close()
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0F0F14))
            .pointerInteropFilter { event ->
                val toolType = event.getToolType(0)
                val device = event.device

                if ((toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER) && device != null) {
                    val incomingFrames = mutableListOf<OmniLogFrame>()
                    val activeAxes = device.motionRanges.map { it.axis }

                    // 1. EXTRACT ALL HISTORICAL AXES VALUES
                    val historySize = event.historySize
                    for (h in 0 until historySize) {
                        val histDetails = mutableListOf<String>()

                        // --- GET HISTORICAL TIMESTAMP ---
                        val histTimestamp = event.getHistoricalEventTime(h)

                        histDetails.add("Time: $histTimestamp")
                        histDetails.add("Action: ${event.action}")
                        histDetails.add("Tool: $toolType")
                        histDetails.add("ButtonMask: ${event.buttonState}")

                        for (axisId in activeAxes) {
                            val axisName = MotionEvent.axisToString(axisId).replace("AXIS_", "")
                            val value = event.getHistoricalAxisValue(axisId, h)
                            histDetails.add("$axisName: ${String.format("%.2f", value)}")
                        }

                        idCounter++
                        val frame = OmniLogFrame(idCounter, histDetails, isHistorical = true, label = "HIST [$h]")
                        incomingFrames.add(frame)

                        messageChannel.trySend("${frame.label} -> ${frame.details.joinToString(" | ")}")
                    }

                    // 2. EXTRACT ALL LIVE CURRENT VALUES
                    val liveDetails = mutableListOf<String>()

                    // --- GET LIVE TIMESTAMP ---
                    val liveTimestamp = event.eventTime

                    liveDetails.add("Time: $liveTimestamp")
                    liveDetails.add("Action: ${event.action}")
                    liveDetails.add("Tool: $toolType")
                    liveDetails.add("ButtonMask: ${event.buttonState}")

                    for (axisId in activeAxes) {
                        val axisName = MotionEvent.axisToString(axisId).replace("AXIS_", "")
                        val value = event.getAxisValue(axisId)
                        liveDetails.add("$axisName: ${String.format("%.2f", value)}")
                    }

                    idCounter++
                    val liveFrame = OmniLogFrame(idCounter, liveDetails, isHistorical = false, label = "LIVE FRAME")
                    incomingFrames.add(liveFrame)

                    messageChannel.trySend("${liveFrame.label} -> ${liveFrame.details.joinToString(" | ")}")

                    frameLogs = (incomingFrames + frameLogs).take(15)
                    true
                } else {
                    false
                }
            }
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {

            // --- SERVER IP INPUT FIELD ---
            OutlinedTextField(
                value = serverIp,
                onValueChange = { serverIp = it },
                label = { Text("Rust Server IP Address", color = Color.Gray) },
                textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color(0xFF1A1A24),
                    unfocusedContainerColor = Color(0xFF1A1A24),
                    focusedIndicatorColor = Color.Magenta
                )
            )

            Text("Hardware Device Metric Stream", color = Color.Magenta, fontSize = 16.sp, modifier = Modifier.padding(bottom = 8.dp))

            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(items = frameLogs, key = { it.id }) { frame ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (frame.isHistorical) Color(0xFF1A1A24) else Color(0xFF142B1A))
                            .padding(8.dp)
                    ) {
                        Text(
                            text = frame.label,
                            color = if (frame.isHistorical) Color.LightGray else Color.Green,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )

                        Text(
                            text = frame.details.joinToString(" | "),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}