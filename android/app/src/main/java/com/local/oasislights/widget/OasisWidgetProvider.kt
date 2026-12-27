package com.local.oasislights.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.local.oasislights.MainActivity
import com.local.oasislights.R
import com.local.oasislights.data.CommandFailure
import com.local.oasislights.data.OasisApi
import com.local.oasislights.data.SessionChangedException
import com.local.oasislights.data.TokenStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject

class OasisWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_WIDGET = "com.local.oasislights.WIDGET_ACTION"
        internal const val EXTRA_CMD = "cmd"
        internal const val CMD_ON = "on"
        internal const val CMD_OFF = "off"
        internal const val CMD_CANDLE = "candle"
        internal const val CMD_GLOW = "glow"
        internal const val CMD_BRIGHT = "bright"

        private val VALID_CMDS = setOf(CMD_ON, CMD_OFF, CMD_CANDLE, CMD_GLOW, CMD_BRIGHT)

        internal fun isValidCommand(cmd: String?): Boolean = cmd != null && cmd in VALID_CMDS

        fun updateAll(context: Context, statusText: String = "Ready") {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, OasisWidgetProvider::class.java))
            for (id in ids) {
                mgr.updateAppWidget(id, buildViews(context, statusText))
            }
        }

        private fun buildViews(context: Context, statusText: String): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.oasis_widget)
            views.setTextViewText(R.id.widget_status, statusText)

            val openIntent = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_title, openIntent)

            fun cmdIntent(cmd: String, reqCode: Int): PendingIntent {
                val i = Intent(context, OasisWidgetActionReceiver::class.java).apply {
                    action = ACTION_WIDGET
                    putExtra(EXTRA_CMD, cmd)
                }
                return PendingIntent.getBroadcast(
                    context,
                    reqCode,
                    i,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }

            views.setOnClickPendingIntent(R.id.btn_all_on, cmdIntent(CMD_ON, 1))
            views.setOnClickPendingIntent(R.id.btn_all_off, cmdIntent(CMD_OFF, 2))
            views.setOnClickPendingIntent(R.id.btn_candle, cmdIntent(CMD_CANDLE, 3))
            views.setOnClickPendingIntent(R.id.btn_glow, cmdIntent(CMD_GLOW, 4))
            views.setOnClickPendingIntent(R.id.btn_bright, cmdIntent(CMD_BRIGHT, 5))
            return views
        }
    }

    override fun onUpdate(context: Context, mgr: AppWidgetManager, appWidgetIds: IntArray) {
        val signedIn = TokenStore(context).hasSession()
        val status = if (signedIn) "Ready" else "Sign in in app"
        for (id in appWidgetIds) {
            mgr.updateAppWidget(id, buildViews(context, status))
        }
    }
}

class OasisWidgetActionReceiver : BroadcastReceiver() {
    internal companion object {
        // A room preset supersedes unsent screen adjustments. Only acknowledged
        // white/off changes invalidate the corresponding remembered RGB levels.
        val started = MutableSharedFlow<Unit>()
        val clearedColors = MutableSharedFlow<Set<String>>()
        private var waiting: Job? = null
        private var sequence = 0L
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != OasisWidgetProvider.ACTION_WIDGET) return
        val cmd = intent.getStringExtra(OasisWidgetProvider.EXTRA_CMD)
        if (!OasisWidgetProvider.isValidCommand(cmd)) return

        val store = TokenStore(context)
        val session = store.sessionGeneration()
        val pending = goAsync()
        OasisWidgetProvider.updateAll(context, "Sending…")
        val ticket = ++sequence
        waiting?.cancel()
        waiting = CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                started.emit(Unit)
                if (withContext(Dispatchers.IO) { store.load(session) } == null) {
                    OasisWidgetProvider.updateAll(context, "Sign in in app")
                    return@launch
                }
                val api = OasisApi(store)
                var nodes = withContext(Dispatchers.IO) { store.loadNodes() }
                if (nodes.isEmpty()) {
                    api.getLights(session)
                    nodes = withContext(Dispatchers.IO) { store.loadNodes() }
                }
                if (nodes.isEmpty()) {
                    OasisWidgetProvider.updateAll(context, "No bulbs")
                    return@launch
                }
                val entries = nodes.map { n ->
                    val dev = JSONObject()
                    when (cmd) {
                        OasisWidgetProvider.CMD_ON -> dev.put(n.keyPower, true)
                        OasisWidgetProvider.CMD_OFF -> dev.put(n.keyPower, false)
                        OasisWidgetProvider.CMD_CANDLE -> dev.put(n.keyPower, true).put(n.keyCct, 2000)
                        OasisWidgetProvider.CMD_GLOW -> dev.put(n.keyPower, true).put(n.keyCct, 2800)
                        OasisWidgetProvider.CMD_BRIGHT -> dev.put(n.keyPower, true).put(n.keyCct, 4000)
                    }
                    n.id to JSONObject().put(n.device, dev)
                }
                try {
                    api.putLatest(session) {
                        waiting = null
                        entries
                    }
                } catch (e: CommandFailure) {
                    if (cmd != OasisWidgetProvider.CMD_ON) {
                        clearedColors.emit(nodes.map { it.id }.toSet() - e.failed)
                    }
                    if (ticket == sequence) OasisWidgetProvider.updateAll(context, "${e.failed.size} unconfirmed")
                    return@launch
                }
                if (cmd != OasisWidgetProvider.CMD_ON) clearedColors.emit(nodes.map { it.id }.toSet())
                val label = when (cmd) {
                    OasisWidgetProvider.CMD_ON -> "All On"
                    OasisWidgetProvider.CMD_OFF -> "All Off"
                    OasisWidgetProvider.CMD_CANDLE -> "Candle 2000K"
                    OasisWidgetProvider.CMD_GLOW -> "Glow 2800K"
                    OasisWidgetProvider.CMD_BRIGHT -> "Bright 4000K"
                    else -> "Done"
                }
                if (ticket == sequence) OasisWidgetProvider.updateAll(context, label)
            } catch (e: CancellationException) {
                throw e
            } catch (_: SessionChangedException) {
                return@launch
            } catch (_: Exception) {
                if (ticket == sequence) OasisWidgetProvider.updateAll(context, "Failed")
            } finally {
                pending.finish()
            }
        }
    }
}
