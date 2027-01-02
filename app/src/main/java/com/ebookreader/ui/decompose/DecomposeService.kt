package com.ebookreader.ui.decompose

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.ebookreader.MainActivity
import com.ebookreader.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 书籍内容分析后台保活服务：在用户切回阅读器或锁屏期间保持网络请求继续完成。
 */
class DecomposeService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var observeJob: Job? = null
    private var bookId: Long = -1L
    private var bookType: String = "general"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getLongExtra(DecomposeViewModel.EXTRA_BOOK_ID, -1L) ?: -1L
        val type = intent?.getStringExtra(DecomposeViewModel.EXTRA_BOOK_TYPE) ?: "general"
        if (id > 0L) {
            bookId = id
            bookType = type
        }

        try {
            ensureChannel()
            val initial = buildNotification("书籍分析", "正在后台整理内容…", ongoing = true)
            startForeground(NOTIFICATION_ID, initial)
        } catch (e: RuntimeException) {
            // 部分系统会在服务已经创建后才拒绝前台提升。保留进程内任务。
            android.util.Log.w("DecomposeService", "无法启动前台通知", e)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        observeJob?.cancel()
        observeJob = scope.launch {
            DecomposeEngine.activeTaskState.collect { s ->
                when (s) {
                    is DecomposeState.Generating -> {
                        val progress = AnalysisProgress(s.stageIndex, s.totalStages, s.done, s.total)
                        notify(progress.title(s.stageTitle), s.currentStepText.take(80), true, progress)
                    }
                    is DecomposeState.NeedsRetry -> {
                        notify("书籍分析等待确认（${s.done}/${s.total}）", "「${s.label.take(30)}」未返回完整摘要，点击进入处理", ongoing = true)
                    }
                    is DecomposeState.Done -> {
                        stopForeground(STOP_FOREGROUND_DETACH)
                        notify("书籍分析已完成", "点击查看完整内容分析", ongoing = false)
                        stopSelf()
                    }
                    is DecomposeState.Error -> {
                        stopForeground(STOP_FOREGROUND_DETACH)
                        notify("书籍分析中断", s.message.take(60), ongoing = false)
                        stopSelf()
                    }
                    DecomposeState.Idle -> {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        observeJob?.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(CHANNEL_ID, "书籍分析", NotificationManager.IMPORTANCE_LOW).apply {
                description = "后台整理书籍内容进度"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun notify(title: String, text: String, ongoing: Boolean, progress: AnalysisProgress? = null) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        try {
            if (nm.areNotificationsEnabled()) {
                nm.notify(NOTIFICATION_ID, buildNotification(title, text, ongoing, progress))
            }
        } catch (e: SecurityException) {
            android.util.Log.w("DecomposeService", "系统拒绝更新分析通知", e)
        }
    }

    private fun buildNotification(title: String, text: String, ongoing: Boolean, progress: AnalysisProgress? = null): Notification {
        val tapIntent = Intent(this, MainActivity::class.java).apply {
            action = "com.ebookreader.OPEN_ANALYSIS"
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (bookId > 0L) {
                putExtra(DecomposeViewModel.EXTRA_BOOK_ID, bookId)
                putExtra(DecomposeViewModel.EXTRA_BOOK_TYPE, bookType)
            }
        }
        val pi = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                if (ongoing) {
                    setProgress(progress?.total ?: 0, progress?.completed ?: 0, progress == null || progress.total == 0)
                }
            }
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "book_analysis_channel"
        private const val NOTIFICATION_ID = 4102
    }
}
