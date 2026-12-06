package dev.antigravity.shared.domain

import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.protocol.ProtobufStepCodec
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Deterministic KMP core micro-benchmarks covering S6 (Markdown streaming/rich parsing)
 * and S7 (605-step binary Protobuf decoding & 100-summary sync diff/sort).
 *
 * Runs as a fast 1-iteration sanity check during regular `jvmTest` (~50 ms), and executes
 * multi-iteration P50/P95 measurements emitting `PERF_METRIC` JSON lines when invoked with
 * `-Dpocketagy.perf.run=true` (e.g. `./scripts/verify.py --suite perf` or release workflows).
 */
class KmpCorePerformanceBenchmarkTest {

    private val fullPerfMode: Boolean =
        System.getProperty("pocketagy.perf.run")?.equals("true", ignoreCase = true) == true
    private val strictMode: Boolean =
        System.getProperty("pocketagy.perf.strict")?.equals("true", ignoreCase = true) == true

    @Test
    fun benchmarkProtobufDecode605Steps() {
        val payload = buildSynthetic605StepsPayload()
        // Warmup
        val warmupSteps = ProtobufStepCodec.decodeStepsResponse(payload, cascadeId = "perf-cas-605")
        assertEquals(605, warmupSteps.size)
        assertEquals(CortexStepType.USER_INPUT, warmupSteps.first().type)
        assertEquals(CortexStepType.PLANNER_RESPONSE, warmupSteps[603].type)

        val iterations = if (fullPerfMode) 15 else 1
        val samplesMs = measureSamplesMs(iterations) {
            val decoded = ProtobufStepCodec.decodeStepsResponse(payload, cascadeId = "perf-cas-605")
            assertEquals(605, decoded.size)
        }
        val p50 = percentile(samplesMs, 0.50)
        val p95 = percentile(samplesMs, 0.95)
        emitMetric(
            metric = "protobufDecode605StepsP95Ms",
            scenario = "S7",
            p50Ms = p50,
            p95Ms = p95,
            iterations = iterations,
        )
        assertTrue(p95 < 150.0, "605-step Protobuf decode P95 exceeded catastrophic ceiling (150ms): $p95 ms")
        if (strictMode) {
            assertTrue(p95 <= 25.0, "605-step Protobuf decode P95 exceeded strict SLO (25ms): $p95 ms")
        }
    }

    @Test
    fun benchmarkMarkdownParse20KbAndStreamingPrefixes() {
        val richDoc = buildSynthetic20KbMarkdown()
        assertTrue(richDoc.length >= 18_000, "Synthetic doc should be ~20KB")

        // Warmup
        val warmupBlocks = AntigravityMarkdownParser.parse(richDoc)
        assertTrue(warmupBlocks.size >= 40)

        val iterations = if (fullPerfMode) 15 else 1
        val fullParseSamples = measureSamplesMs(iterations) {
            val blocks = AntigravityMarkdownParser.parse(richDoc)
            assertTrue(blocks.isNotEmpty())
        }
        val fullP50 = percentile(fullParseSamples, 0.50)
        val fullP95 = percentile(fullParseSamples, 0.95)
        emitMetric(
            metric = "markdownParse20KbP95Ms",
            scenario = "S6",
            p50Ms = fullP50,
            p95Ms = fullP95,
            iterations = iterations,
        )
        assertTrue(fullP95 < 60.0, "20KB Markdown parse P95 exceeded catastrophic ceiling (60ms): $fullP95 ms")
        if (strictMode) {
            assertTrue(fullP95 <= 8.0, "20KB Markdown parse P95 exceeded strict SLO (8ms): $fullP95 ms")
        }

        // Simulate 30 streaming prefix updates (appending chunks progressively)
        val streamTarget = richDoc.take(6_000)
        val frames = 30
        val prefixes = (1..frames).map { step ->
            val end = ((streamTarget.length * step) / frames).coerceAtMost(streamTarget.length)
            streamTarget.substring(0, end)
        }
        val streamIterations = if (fullPerfMode) 5 else 1
        val streamTotals = measureSamplesMs(streamIterations) {
            var totalBlocks = 0
            for (prefix in prefixes) {
                totalBlocks += AntigravityMarkdownParser.parse(prefix).size
            }
            assertTrue(totalBlocks > frames)
        }
        val streamP50 = percentile(streamTotals, 0.50)
        val streamP95 = percentile(streamTotals, 0.95)
        emitMetric(
            metric = "markdownStreamingPrefix30FramesTotalMs",
            scenario = "S6",
            p50Ms = streamP50,
            p95Ms = streamP95,
            iterations = streamIterations,
        )
        assertTrue(
            streamP95 < 600.0,
            "30-frame streaming Markdown total exceeded catastrophic ceiling (600ms): $streamP95 ms",
        )
        if (strictMode) {
            assertTrue(
                streamP95 <= 80.0,
                "30-frame streaming Markdown total exceeded strict SLO (80ms): $streamP95 ms",
            )
        }
    }

    @Test
    fun benchmarkSummarySortAndProjectGrouping100Items() {
        val summaries = buildSynthetic100Summaries()
        val iterations = if (fullPerfMode) 30 else 1
        val samples = measureSamplesMs(iterations) {
            val grouped = summaries
                .sortedWith(
                    compareByDescending<CascadeSummary> { it.isPinned }
                        .thenByDescending { it.status == CortexStepStatus.IN_PROGRESS }
                        .thenByDescending { it.updatedAtEpochMs },
                )
                .groupBy { it.workspaceUri }
            assertEquals(10, grouped.size)
        }
        val p50 = percentile(samples, 0.50)
        val p95 = percentile(samples, 0.95)
        emitMetric(
            metric = "summaryDiffSort100ItemsP95Ms",
            scenario = "S7",
            p50Ms = p50,
            p95Ms = p95,
            iterations = iterations,
        )
        assertTrue(p95 < 30.0, "100-summary sort/group P95 exceeded ceiling (30ms): $p95 ms")
        if (strictMode) {
            assertTrue(p95 <= 3.0, "100-summary sort/group P95 exceeded strict SLO (3ms): $p95 ms")
        }
    }

    private fun buildSynthetic605StepsPayload(): ByteArray {
        val out = ArrayList<Byte>(64 * 1024)
        for (i in 0 until 605) {
            val stepMsg = ArrayList<Byte>(128)
            if (i % 2 == 0) {
                stepMsg.addAll(listOf(0x08, 14, 0x20, 3))
                val query = "Inspect module sample-svc step #$i and verify latency budget".encodeToByteArray()
                val uiMsg = byteArrayOf(0x0A) + ProtobufStepCodec.encodeVarint(query.size.toULong()) + query
                stepMsg.addAll(ProtobufStepCodec.encodeVarint(((19 shl 3) or 2).toULong()).toList())
                stepMsg.addAll(ProtobufStepCodec.encodeVarint(uiMsg.size.toULong()).toList())
                stepMsg.addAll(uiMsg.toList())
            } else {
                stepMsg.addAll(listOf(0x08, 15, 0x20, 3))
                val resp = "Step #$i completed cleanly with `validateLatency()` passing.".encodeToByteArray()
                val think = "Checking step #$i dependencies and fallback behavior.".encodeToByteArray()
                val prMsg = byteArrayOf(0x0A) + ProtobufStepCodec.encodeVarint(resp.size.toULong()) + resp +
                    byteArrayOf(0x1A) + ProtobufStepCodec.encodeVarint(think.size.toULong()) + think
                stepMsg.addAll(ProtobufStepCodec.encodeVarint(((20 shl 3) or 2).toULong()).toList())
                stepMsg.addAll(ProtobufStepCodec.encodeVarint(prMsg.size.toULong()).toList())
                stepMsg.addAll(prMsg.toList())
            }
            out.add(0x0A)
            out.addAll(ProtobufStepCodec.encodeVarint(stepMsg.size.toULong()).toList())
            out.addAll(stepMsg)
        }
        return out.toByteArray()
    }

    private fun buildSynthetic20KbMarkdown(): String = buildString(22_000) {
        appendLine("# End-to-End Performance Benchmark Fixture")
        appendLine()
        for (section in 1..14) {
            appendLine("## $section. Module `sample-svc-$section` Latency Audit")
            appendLine()
            appendLine("> [!NOTE]")
            appendLine("> Synthetic benchmark section $section validating **headings**, `inline code`, ~~old paths~~, and [file links](file:///Users/dev/sample-svc/Handler$section.kt#L10-L42).")
            appendLine()
            appendLine("1. Verify cold startup trace budget in `StartupCoordinator$section.kt`")
            appendLine("  - Check `MainActor` / `MainLooper` zero-blocking invariants")
            appendLine("    - [x] Frame 0 rendered without synchronous disk reads")
            appendLine()
            appendLine("| Metric | Baseline | Target | Status |")
            appendLine("| :--- | :---: | :---: | ---: |")
            appendLine("| Cold TTID | `420ms` | `350ms` | **Tracked** |")
            appendLine("| Drawer Hitch | `6.4ms/s` | `2.0ms/s` | **Tracked** |")
            appendLine()
            appendLine("```kotlin")
            appendLine("fun benchmarkSection$section(items: List<Int>): Int {")
            appendLine("    return items.fold(0) { acc, v -> acc + (v * $section) }")
            appendLine("}")
            appendLine("```")
            appendLine()
        }
    }

    private fun buildSynthetic100Summaries(): List<CascadeSummary> =
        (0 until 100).map { idx ->
            CascadeSummary(
                cascadeId = "perf-cas-$idx",
                title = "Synthetic Task #$idx — optimize pipeline",
                workspaceUri = "file:///Users/dev/sample-repo-${idx % 10}",
                status = if (idx < 5) CortexStepStatus.IN_PROGRESS else CortexStepStatus.DONE,
                stepCount = 10 + (idx * 3),
                updatedAtEpochMs = 1_760_000_000_000L - (idx * 60_000L),
                isPinned = idx < 4,
            )
        }

    private inline fun measureSamplesMs(iterations: Int, block: () -> Unit): List<Double> {
        val samples = ArrayList<Double>(iterations)
        repeat(iterations) {
            val start = System.nanoTime()
            block()
            val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
            samples.add(elapsedMs)
        }
        return samples
    }

    private fun percentile(values: List<Double>, p: Double): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val index = (ceil(sorted.size * p).toInt() - 1).coerceIn(0, sorted.lastIndex)
        return sorted[index]
    }

    private fun emitMetric(
        metric: String,
        scenario: String,
        p50Ms: Double,
        p95Ms: Double,
        iterations: Int,
    ) {
        val line = buildString {
            append("PERF_METRIC ")
            append("""{"suite":"kmp","scenario":"$scenario","metric":"$metric",""")
            append(""""p50":${"%.3f".format(p50Ms)},"p95":${"%.3f".format(p95Ms)},"value":${"%.3f".format(p95Ms)},""")
            append(""""unit":"ms","iterations":$iterations}""")
        }
        println(line)
    }
}
