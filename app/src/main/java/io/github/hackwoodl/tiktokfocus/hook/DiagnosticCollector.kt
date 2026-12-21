package io.github.hackwoodl.tiktokfocus.hook

import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.widget.TextView
import io.github.hackwoodl.tiktokfocus.XLog
import io.github.hackwoodl.tiktokfocus.core.logic.TikTokFeedMatcher

/**
 * Diagnostic helper: active strictly in VERBOSE log mode while per-process quota remains.
 * - Non-feed views emit a single compact summary line (avoiding duplicate nested dumps);
 * - Feed fragments emit at most 20 key nodes (skipping GONE ViewStubs), one line per XLog call
 *   so logMaxEntries strictly bounds logcat and LSPosed output;
 * - Per-view dedup key is tied to XLog.policyGeneration() so switching policy/resetting counter
 *   allows fresh captures without restarting TikTok.
 */
object DiagnosticCollector {

    private const val MAX_DUMP_DEPTH = 10
    private const val MAX_NODES_PER_FEED = 20

    fun maybeDump(
        root: View,
        fragName: String,
        parentName: String?,
        method: String,
        match: TikTokFeedMatcher.MatchResult
    ) {
        if (!HostBridgeClient.config.diagnosticEnabled || !XLog.isVerboseAvailable()) return
        try {
            val gen = XLog.policyGeneration()
            if (root.getTag(HookAnchors.KEY_DUMPED) == gen) return
            root.setTag(HookAnchors.KEY_DUMPED, gen)

            XLog.d("DIAG[$method] frag=$fragName parent=$parentName match=$match root=${root.javaClass.simpleName} bounds=${boundsOf(root)}")
            if (match !is TikTokFeedMatcher.MatchResult.Feed || root !is ViewGroup) return

            val lines = ArrayList<String>(MAX_NODES_PER_FEED)
            collectTree(root, 0, lines)
            for (line in lines) {
                if (!XLog.isVerboseAvailable()) break
                XLog.d(line)
            }
        } catch (_: Throwable) {}
    }

    private fun collectTree(v: View, depth: Int, out: MutableList<String>) {
        if (depth > MAX_DUMP_DEPTH || out.size >= MAX_NODES_PER_FEED) return
        if (v is ViewStub && v.visibility == View.GONE) return
        try {
            val sb = StringBuilder()
            sb.append("  ".repeat(depth)).append(v.javaClass.simpleName)
            idNameOf(v)?.let { sb.append(" id=").append(it) }
            sb.append(" ").append(boundsOf(v)).append(" vis=").append(visName(v.visibility))
            if (v is TextView) {
                val s = v.text?.toString()?.replace('\n', ' ')?.trim()
                if (!s.isNullOrEmpty()) sb.append(" text=\"").append(s.take(40)).append("\"")
            }
            v.contentDescription?.toString()?.replace('\n', ' ')?.let {
                if (it.isNotEmpty()) sb.append(" desc=\"").append(it.take(40)).append("\"")
            }
            out.add(sb.toString())
        } catch (_: Throwable) {}
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                if (out.size >= MAX_NODES_PER_FEED) return
                val c = try { v.getChildAt(i) } catch (_: Throwable) { null } ?: continue
                collectTree(c, depth + 1, out)
            }
        }
    }

    private fun idNameOf(v: View): String? = try {
        if (v.id == View.NO_ID) null else v.resources.getResourceEntryName(v.id)
    } catch (_: Throwable) {
        null
    }

    private fun visName(vis: Int): String = when (vis) {
        View.VISIBLE -> "V"
        View.INVISIBLE -> "I"
        View.GONE -> "G"
        else -> "?"
    }

    private fun boundsOf(v: View): String = try {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        "[${loc[0]},${loc[1]}][${loc[0] + v.width},${loc[1] + v.height}]"
    } catch (_: Throwable) {
        "?"
    }
}
