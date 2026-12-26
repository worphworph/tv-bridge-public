"""TV-owned notice placement: existing transient view, no window/Toast hacks."""
def once(s,a,b):
    if s.count(a)!=1: raise ValueError("notice anchor missing/ambiguous: "+a[:100])
    return s.replace(a,b)

def notification(s):
    s=once(s,'    private var vb: ViewNotificationBinding','''    private var vb: ViewNotificationBinding
    private var holdDuration = DISAPPEARING_DELAY
    private var stayInPlace = false
    private val disappear = Runnable { animateDisappearing() }''')
    start=s.index('        private var lastView: NotificationView? = null')
    end=s.index('\n    /** It shows at the top:',start)
    s=s[:start]+'''        private var lastView: java.lang.ref.WeakReference<NotificationView>? = null

        /** Existing single transient notice. Only TV callers supply an already-visible bottom toolbar. */
        fun show(parent: RelativeLayout, @DrawableRes icon: Int, message: String, top: Boolean = false,
                 above: android.view.View? = null, duration: Long = DISAPPEARING_DELAY,
                 wrapText: Boolean = false, tvPlacement: Boolean = false): NotificationView {
            val old = lastView?.get()
            val replacing = old?.isAttachedToWindow == true
            old?.removeNow()
            val view = NotificationView(parent.context)
            view.setIcon(icon)
            view.setMessage(message)
            view.atTop = top
            view.holdDuration = duration
            view.stayInPlace = tvPlacement
            if (wrapText) {
                view.vb.tvMessage.isSingleLine = false
                view.vb.tvMessage.maxLines = 2
                view.vb.tvMessage.ellipsize = android.text.TextUtils.TruncateAt.END
            }
            view.elevation = parent.resources.getDimension(R.dimen.ds_toast_elevation)
            parent.addView(view, view.position(parent, above))
            lastView = java.lang.ref.WeakReference(view)
            if (replacing) view.postDelayed(view.disappear, view.holdDuration)
            else view.animateAppearing()
            return view
        }

        /** Reposition a currently attached bottom notice at toolbar transition boundaries only. */
        fun moveAbove(parent: RelativeLayout, above: android.view.View?) {
            val current = lastView?.get() ?: return
            if (current.parent === parent && !current.atTop)
                current.layoutParams = current.position(parent, above)
        }

        fun dismiss(parent: RelativeLayout) {
            lastView?.get()?.takeIf { it.parent === parent }?.removeNow()
        }
    }

    private fun position(parent: RelativeLayout, above: android.view.View?): RelativeLayout.LayoutParams =
        RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            addRule(RelativeLayout.CENTER_HORIZONTAL)
            if (atTop) {
                addRule(RelativeLayout.ALIGN_PARENT_TOP)
                topMargin = parent.resources.getDimensionPixelSize(R.dimen.ds_toast_margin_top)
            } else if (above != null && above.parent === parent && above.id != android.view.View.NO_ID &&
                above.visibility == android.view.View.VISIBLE) {
                addRule(RelativeLayout.ABOVE, above.id)
                bottomMargin = (12 * parent.resources.displayMetrics.density).toInt()
            } else {
                addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                bottomMargin = parent.resources.getDimensionPixelSize(R.dimen.ds_toast_margin_bottom)
            }
        }
'''+s[end:]
    s=once(s,'        vb = ViewNotificationBinding.inflate(LayoutInflater.from(context), this, true)','''        vb = ViewNotificationBinding.inflate(LayoutInflater.from(context), this, true)
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = false
        vb.tvMessage.accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE''')
    start=s.index('    private fun animateDisappearing()')
    end=s.index('\n    fun setMessage',start)
    s=s[:start]+'''    private fun removeNow() {
        removeCallbacks(disappear)
        lastAnimator?.cancel()
        lastAnimator = null
        (parent as? ViewGroup)?.removeView(this)
        if (lastView?.get() === this) lastView = null
    }

    private fun animateDisappearing() {
        // Bottom banners fade in place: they never slide across a toolbar during reveal.
        val away = if (atTop) -height.toFloat() else if (stayInPlace) 0f else height.toFloat()
        lastAnimator = animate().alpha(0f).translationY(away).setDuration(DISAPPEARING_DURATION).withEndAction {
            lastAnimator = null
            removeNow()
        }.also { it.start() }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(disappear)
        lastAnimator?.cancel()
        lastAnimator = null
        if (lastView?.get() === this) lastView = null
        super.onDetachedFromWindow()
    }
'''+s[end:]
    return once(s,'''            postDelayed({
                animateDisappearing()
            }, DISAPPEARING_DELAY)''','''            postDelayed(disappear, holdDuration)''')

def layout(s):
    return once(s,'    android:layout_height="@dimen/ds_size_toast_height"','''    android:layout_height="wrap_content"
    android:minHeight="@dimen/ds_size_toast_height"''')

def shell(s):
    # Only the TV shell; phone and external/system notifications remain unchanged.
    s=s.replace('NotificationView.show(vb.rlRoot, ', 'bridgeShowNotice(')
    s=once(s,'\n    override fun showMessage(icon: Int, message: String) {','''
    private fun bridgeShowNotice(icon: Int, message: String, top: Boolean = false,
                                 duration: Long = NotificationView.DISAPPEARING_DELAY, wrapText: Boolean = false) {
        if (activity.isFinishing || activity.isDestroyed) return
        NotificationView.show(vb.rlRoot, icon, message, top,
            bridgePageToolsView?.takeIf { it.visibility == View.VISIBLE }, duration, wrapText, tvPlacement = true)
    }

    private fun bridgeLocalToast(message: String, long: Boolean = true) =
        bridgeShowNotice(R.drawable.ic_info, message, duration = if (long) 3500L else 2000L, wrapText = true)

    override fun showMessage(icon: Int, message: String) {''')
    s=once(s,'''                        android.widget.Toast.makeText(activity, if (saved) R.string.bridge_preview_saved else R.string.bridge_preview_save_failed,
                            android.widget.Toast.LENGTH_LONG).show()''','''                        bridgeLocalToast(activity.getString(if (saved) R.string.bridge_preview_saved else R.string.bridge_preview_save_failed))''')
    for msg in [
        '"Zezwolono na 5 minut. Ponów czynność."',
        '"Zezwolono dla tej strony. Ponów czynność."',
        'message',
        '"Ustawienia zmieniły się — otwórz panel ponownie"']:
        s=once(s,'android.widget.Toast.makeText(activity, '+msg+', android.widget.Toast.LENGTH_LONG).show()' if msg!='message' else
            'android.widget.Toast.makeText(activity,message,android.widget.Toast.LENGTH_LONG).show()',
            'bridgeLocalToast('+msg+')')
    s=once(s,'android.widget.Toast.makeText(activity, "Listy filtrów są aktualizowane", android.widget.Toast.LENGTH_SHORT).show()',
        'bridgeLocalToast("Listy filtrów są aktualizowane", long = false)')
    s=once(s,'        tools.visibility = View.VISIBLE\n        tools.alpha = 0f','''        tools.visibility = View.VISIBLE
        NotificationView.moveAbove(vb.rlRoot, tools)
        tools.alpha = 0f''')
    s=once(s,'                tools.visibility = View.GONE\n            }.start()','''                tools.visibility = View.GONE
                NotificationView.moveAbove(vb.rlRoot, null)
            }.start()''')
    s=once(s,'            override fun onPause(owner: LifecycleOwner) {\n                vb.vTabs.finishTabMove','''            override fun onPause(owner: LifecycleOwner) {
                NotificationView.dismiss(vb.rlRoot)
                vb.vTabs.finishTabMove''')
    return once(s,'            override fun onDestroy(owner: LifecycleOwner) {\n                BridgeAdaptiveMenus.detach(activity)','''            override fun onDestroy(owner: LifecycleOwner) {
                NotificationView.dismiss(vb.rlRoot)
                BridgeAdaptiveMenus.detach(activity)''')

def apply(root, here):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    for path,transform in ((app/'activity/main/TvShell.kt',shell),
                           (app/'widgets/NotificationView.kt',notification),
                           (root/'app/src/main/res/layout/view_notification.xml',layout)):
        path.write_text(transform(path.read_text()))
