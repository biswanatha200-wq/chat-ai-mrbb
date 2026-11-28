package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.DeepInsightSummary
import com.example.data.model.LocalModelConfig
import com.example.data.model.ModelEngineType
import com.example.data.model.Persona
import com.example.ui.theme.LocalChatPalette
import com.example.ui.viewmodel.UiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsDashboardScreen(
    personasState: UiState<List<Persona>>,
    modelsState: UiState<List<LocalModelConfig>>,
    deepInsightsState: UiState<DeepInsightSummary>?,
    onGenerateDeepInsights: () -> Unit
) {
    val chatPalette = LocalChatPalette.current
    val personas = (personasState as? UiState.Success)?.data.orEmpty()
    val models = (modelsState as? UiState.Success)?.data.orEmpty()

    val stats = remember(personas) {
        val totalMsgs = personas.sumOf { it.messageCount }
        val avgLat = if (personas.isNotEmpty()) {
            personas.filter { it.avgLatencyMs > 0 }.map { it.avgLatencyMs }.average().takeIf { !it.isNaN() }?.toInt() ?: 0
        } else 0
        val peakBond = personas.maxOfOrNull { it.bondScore } ?: 0
        val localCnt = personas.count { it.modelEngine == ModelEngineType.LOCAL_GGUF.name }
        listOf(totalMsgs, avgLat, peakBond, localCnt, personas.size - localCnt)
    }
    val totalMessages = stats[0]
    val avgLatency = stats[1]
    val topBond = stats[2]
    val localCount = stats[3]
    val cloudCount = stats[4]

    var playChartAnim by remember { mutableStateOf(false) }
    LaunchedEffect(personas.size) { playChartAnim = true }
    val animProgress by animateFloatAsState(
        targetValue = if (playChartAnim) 1f else 0f,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "chart_reveal"
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Insights, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Analytics & Insights", fontWeight = FontWeight.Bold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "kpi_row", contentType = "kpi") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricTile("Personas", personas.size.toString(), Modifier.weight(1f))
                    MetricTile("Messages", totalMessages.toString(), Modifier.weight(1f))
                    MetricTile("Latency", "${avgLatency}ms", Modifier.weight(1f))
                    MetricTile("Peak Bond", "$topBond%", Modifier.weight(1f))
                }
            }

            item(key = "bond_chart", contentType = "chart") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = chatPalette.elevatedCard),
                    border = BorderStroke(1.dp, chatPalette.hairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Emotional Bond & Trust Telemetry",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (personas.isEmpty()) {
                            Text(
                                text = "Start chatting with personas to visualize bond velocity and trust growth.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            val primaryColor = MaterialTheme.colorScheme.primary
                            val secondaryColor = MaterialTheme.colorScheme.secondary
                            val trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
                            val topPersonas = remember(personas) { personas.take(6) }

                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(145.dp)
                            ) {
                                val count = topPersonas.size
                                if (count > 0) {
                                    val groupWidth = size.width / count
                                    val barW = (groupWidth * 0.28f).coerceAtMost(32f)
                                    topPersonas.forEachIndexed { idx, p ->
                                        val cx = idx * groupWidth + groupWidth / 2f
                                        val bondH = size.height * (p.bondScore / 100f) * animProgress
                                        val trustH = size.height * (p.trustScore / 100f) * animProgress

                                        drawRoundRect(
                                            color = trackColor,
                                            topLeft = Offset(cx - barW - 4f, 0f),
                                            size = Size(barW, size.height),
                                            cornerRadius = CornerRadius(10f, 10f)
                                        )
                                        drawRoundRect(
                                            color = primaryColor,
                                            topLeft = Offset(cx - barW - 4f, size.height - bondH),
                                            size = Size(barW, bondH),
                                            cornerRadius = CornerRadius(10f, 10f)
                                        )

                                        drawRoundRect(
                                            color = trackColor,
                                            topLeft = Offset(cx + 4f, 0f),
                                            size = Size(barW, size.height),
                                            cornerRadius = CornerRadius(10f, 10f)
                                        )
                                        drawRoundRect(
                                            color = secondaryColor,
                                            topLeft = Offset(cx + 4f, size.height - trustH),
                                            size = Size(barW, trustH),
                                            cornerRadius = CornerRadius(10f, 10f)
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                topPersonas.forEach { p ->
                                    Text(
                                        text = p.name.split(" ").first(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                text = "Emerald: Emotional Bond • Blue: Trust Score",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item(key = "mix_chart", contentType = "mix") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = chatPalette.elevatedCard),
                    border = BorderStroke(1.dp, chatPalette.hairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val primaryColor = MaterialTheme.colorScheme.primary
                        val secondaryColor = MaterialTheme.colorScheme.secondary
                        val total = (localCount + cloudCount).coerceAtLeast(1)
                        val localSweep = 360f * (localCount.toFloat() / total.toFloat()) * animProgress

                        Canvas(modifier = Modifier.size(76.dp)) {
                            drawArc(
                                color = secondaryColor,
                                startAngle = -90f,
                                sweepAngle = 360f * animProgress,
                                useCenter = false,
                                style = Stroke(width = 16f, cap = StrokeCap.Round)
                            )
                            if (localSweep > 0f) {
                                drawArc(
                                    color = primaryColor,
                                    startAngle = -90f,
                                    sweepAngle = localSweep,
                                    useCenter = false,
                                    style = Stroke(width = 16f, cap = StrokeCap.Round)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Hybrid Inference Mix", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                text = "Local GGUF Personas: $localCount • Gemini Cloud: $cloudCount",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Registered Local Models: ${models.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            item(key = "deep_insights", contentType = "deep_ai") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = chatPalette.elevatedCard),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Personalized AI Insights", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = onGenerateDeepInsights,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("generate_insights_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Analyze")
                            }
                        }

                        when (deepInsightsState) {
                            null -> Text(
                                text = "Tap Analyze to synthesize emotional bond trajectories, persona resonance, and hardware latency recommendations using Gemini 3.8 Flash.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            is UiState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("Synthesizing cross-persona telemetry…", style = MaterialTheme.typography.bodySmall)
                            }
                            is UiState.Error -> Text(
                                text = deepInsightsState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            is UiState.Success -> {
                                val ins = deepInsightsState.data
                                Text(ins.headline, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                InsightRow("Emotional Trend", ins.emotionalTrend)
                                InsightRow("Top Connection", ins.topPersonaInsight)
                                InsightRow("Latency Optimization", ins.latencyRecommendation)
                                Text(
                                    text = "Workspace Engagement Index: ${ins.engagementScore}/100",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    val chatPalette = LocalChatPalette.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = chatPalette.elevatedCard,
        border = BorderStroke(1.dp, chatPalette.hairlineBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.height(2.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun InsightRow(label: String, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}
