package com.oguripet
import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.*
import android.widget.ImageView

class OverlayService : Service() {
  companion object { var pet: ImageView? = null }
  override fun onBind(i: Intent?) = null
  override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
    val nm = getSystemService(NotificationManager::class.java)
    nm.createNotificationChannel(NotificationChannel("pet", "OguriPet", NotificationManager.IMPORTANCE_LOW))
    val stop = PendingIntent.getService(this, 1, Intent(this, OverlayService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
    val n = Notification.Builder(this, "pet").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("OguriPet")
      .addAction(Notification.Action.Builder(null, t("Fechar", "Close"), stop).build()).build()
    if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
    if (i?.action == "stop" || !Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
    if (pet == null) show()
    return START_STICKY
  }
  private fun show() {
    val wm = getSystemService(WindowManager::class.java)
    val size = (130 * resources.displayMetrics.density).toInt()
    val lp = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
      WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
    lp.gravity = Gravity.TOP or Gravity.START; lp.x = 40; lp.y = 300
    val v = ImageView(this).apply { chibi(false) }
    val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
      override fun onDoubleTap(e: MotionEvent): Boolean {
        startActivity(Intent(this@OverlayService, ChatActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true
      }
    })
    var dx = 0f; var dy = 0f
    v.setOnTouchListener { _, e ->
      taps.onTouchEvent(e)
      if (e.action == MotionEvent.ACTION_DOWN) { dx = lp.x - e.rawX; dy = lp.y - e.rawY }
      if (e.action == MotionEvent.ACTION_MOVE) { lp.x = (dx + e.rawX).toInt(); lp.y = (dy + e.rawY).toInt(); wm.updateViewLayout(v, lp) }
      true
    }
    wm.addView(v, lp); pet = v
  }
  override fun onDestroy() { pet?.let { getSystemService(WindowManager::class.java).removeView(it) }; pet = null }
}
