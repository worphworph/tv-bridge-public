package com.phlox.tvwebbrowser.activity.main

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.widget.SwitchCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.RecyclerView
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.Collections
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.activity.main.view.*

/**
 * An explicitly declared semantic registry for TV menu/panel views. XML tags
 * are generated from the actual resource/style declarations at overlay time,
 * stored as inert keyed tags; read only while adaptive colors are enabled.
 */
internal object BridgeAdaptiveMenus {
    private var owner = WeakReference<Activity>(null)
    private var current: BridgeAdaptivePalette? = null
    private val entries = WeakHashMap<View, MutableMap<String, Slot>>()
    private val dialogs = WeakHashMap<Dialog, Slot>()
    private var revision = 0L
    private val dialogLists = Collections.newSetFromMap(WeakHashMap<ListView, Boolean>())
    private val surfaceRoots = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val inspectedViews = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val boundRoots = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val recyclers = Collections.newSetFromMap(WeakHashMap<RecyclerView, Boolean>())
    private val recycledAttachment = object : RecyclerView.OnChildAttachStateChangeListener {
        override fun onChildViewAttachedToWindow(view: View) { reveal(view) }
        override fun onChildViewDetachedFromWindow(view: View) = Unit
    }
    private val tintCache = HashMap<Long, ColorStateList>()
    private class Slot(var role: String, original: Any?) {
        val state = BridgeAdaptiveMenuSlot(original)
        var lastPalette: BridgeAdaptivePalette? = null
    }
    private val attachment = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) { reveal(view) }
        override fun onViewDetachedFromWindow(view: View) = Unit
    }

    private fun activity(context: Context): Activity? {
        var c = context
        repeat(12) {
            if (c is Activity) return c as Activity
            val base = (c as? ContextWrapper)?.baseContext ?: return null
            if (base === c) return null
            c = base
        }
        return null
    }

    fun apply(activity: Activity, palette: BridgeAdaptivePalette?, vararg roots: View) {
        if (owner.get() !== activity) {
            clear()
            owner = WeakReference(activity)
        }
        // OFF has no live registry, listeners, pending scans, or root traversal.
        if (palette == null) {
            if (current != null) stopAdaptive()
            return
        }
        if (current == palette) return
        val starting = current == null
        current = palette
        revision++
        tintCache.clear()
        // Only explicit currently shown surfaces; never visit hidden panels or
        // the global role registry on palette changes.
        if (starting) {
            surfaceRoots.addAll(roots)
            for (root in roots) when (root) {
                is DownloadsScreenView, is HistoryScreenView, is TvSendScreenView -> rememberRole(root,"bg","panel")
                is SettingsScreenView, is BarLayoutEditorView -> rememberRole(root,"bg","toolbar")
                is AddressSuggestionsView -> rememberRole(root,"bg","#ds_menu_bg")
            }
        }
        roots.forEach { if (visible(it)) reveal(it) }
        for ((dialog, slot) in dialogs.toList()) {
            val decor=dialog.window?.decorView
            if (dialog.isShowing && decor != null && visible(decor)) {
                applyDialog(dialog, slot)
                reveal(decor)
            }
        }
    }

    fun detach(activity: Activity) {
        if (owner.get() === activity) clear()
    }

    private fun clear() {
        if (current != null) stopAdaptive()
        owner.clear()
    }

    private fun stopAdaptive() {
        current = null
        revision++
        // Restore only values under our control, once, including hidden views.
        // Dormant role tags contain only semantic strings/flags (no Activity or Drawable).
        for ((view, map) in entries.toList()) {
            applyView(view,map)
        }
        for ((dialog,slot) in dialogs.toList()) if (dialog.isShowing) applyDialog(dialog,slot)
        for (root in boundRoots.toList()) root.removeOnAttachStateChangeListener(attachment)
        for (list in dialogLists.toList()) list.setOnHierarchyChangeListener(null)
        for (list in recyclers.toList()) list.removeOnChildAttachStateChangeListener(recycledAttachment)
        entries.clear()
        dialogs.clear()
        dialogLists.clear()
        recyclers.clear()
        boundRoots.clear()
        inspectedViews.clear()
        surfaceRoots.clear()
        tintCache.clear()
    }

    fun bind(root: View) {
        if (current == null || owner.get() == null || activity(root.context) !== owner.get()) return
        // An inflated/cached holder may not yet have a parent. Its sole attach
        // hook is removed on OFF. Visible descendants are bound on real attach.
        if (boundRoots.add(root)) {
            root.addOnAttachStateChangeListener(attachment)
            reveal(root)
        }
    }

    fun reveal(root: View) {
        if (current == null || !visible(root) || activity(root.context) !== owner.get() || !inSurface(root)) return
        revealVisible(root)
    }

    private fun inSurface(view: View): Boolean {
        var node: View?=view
        while (node != null) {
            if (surfaceRoots.contains(node)) return true
            node=node.parent as? View
        }
        return false
    }

    private fun revealVisible(root: View) {
        if (inspectedViews.add(root)) bindSingle(root)
        else entries[root]?.let { applyView(root,it) }
        if (root is RecyclerView) {
            if (recyclers.add(root)) root.addOnChildAttachStateChangeListener(recycledAttachment)
        }
        if (root is ViewGroup) for (i in 0 until root.childCount) {
            val child=root.getChildAt(i)
            if (visible(child)) revealVisible(child)
        }
    }

    /** Only native explicit visibility transitions call these helpers. */
    fun setVisible(view: View, show: Boolean) = setVisibility(view, if (show) View.VISIBLE else View.GONE)
    fun setVisibility(view: View, visibility: Int) {
        if (view.visibility == visibility) return
        view.visibility = visibility
        if (visibility == View.VISIBLE) reveal(view)
    }

    fun inflate(inflater: LayoutInflater, layout: Int, parent: ViewGroup?, attach: Boolean): View {
        val view = inflater.inflate(layout, parent, false)
        bind(view)
        if (attach) requireNotNull(parent).addView(view)
        return view
    }

    fun bindSurface(view: View, role: String) = register(view, "bg", role)

    // The row's placeholder icon is a native asset. Favicon replaces it, never tinted.
    fun nativeIcon(view: ImageView) = register(view, "icon", "text")
    fun actualImage(view: ImageView) {
        // Caller already installed the real favicon and removed its placeholder tint.
        // Keep a dormant "no icon role" override, even when adaptive colors are OFF.
        rememberRole(view,"icon",null)
        if (current == null) return
        val map = entries[view] ?: return
        map.remove("icon")
        if (map.isEmpty()) {
            entries.remove(view)
        }
    }

    fun searchHighlight(view: TextView) = register(view,"highlight","selected")

    fun refresh(view: View) {
        if (current == null) return
        if (visible(view)) entries[view]?.let { applyView(view,it) }
    }

    fun fieldBusy(view: TextView, busy: Boolean) {
        // The flag is dormant data, not a registry/listener, and survives an OFF/ON cycle.
        val flag = if (busy) true else null
        if (view.getTag(R.id.bridge_adaptive_menu_busy) != flag)
            view.setTag(R.id.bridge_adaptive_menu_busy,flag)
        if (current == null) return
        val slot=entries[view]?.get("text") ?: return
        // The renderer deliberately hides the label while its spinner is active.
        slot.state.setSuppressed(busy)
        if (busy) slot.lastPalette = null
        else if (visible(view)) applySlot(view,"text",slot)
    }

    fun bindDialog(dialog: Dialog) {
        if (current == null) return
        val active = owner.get() ?: return
        if (activity(dialog.context) !== active) return
        val window = dialog.window ?: return
        val decor = window.decorView
        surfaceRoots.add(decor)
        val slot = dialogs.getOrPut(dialog) { Slot("#ds_dialog_bg", decor.background) }
        applyDialog(dialog,slot)
        bind(decor)
        // Dialogs are a known, explicitly bounded semantic surface. Standard
        // text, option selectors and buttons use dialog roles. No image tinting.
        fun content(v: View) {
            bindSingle(v)
            when (v) {
                is EditText -> { register(v,"text","text");register(v,"hint","secondary") }
                is CompoundButton -> { register(v,"text","text");register(v,"check","accent") }
                is Button -> { register(v,"text","text");register(v,"bg","#ds_icon_button_bg") }
                is TextView -> register(v,"text","text")
            }
            if(v is ListView && entries[v]?.containsKey("selector") != true) {
                register(v,"selector","#ds_menu_row_bg")
                dialogLists.add(v)
                v.setOnHierarchyChangeListener(object: ViewGroup.OnHierarchyChangeListener {
                    override fun onChildViewAdded(parent: View?, child: View?) {
                        if (current != null) child?.let { content(it); bind(it) }
                    }
                    override fun onChildViewRemoved(parent: View?, child: View?) {}
                })
            }
            if(v is ViewGroup) for(i in 0 until v.childCount) content(v.getChildAt(i))
        }
        content(decor)
    }

    // Static XML role metadata uses Android's keyed <tag> element; app-owned
    // view.tag remains untouched (notably recycled Downloads/filter row tags).
    @Suppress("UNCHECKED_CAST")
    private fun dynamicRoles(view: View): MutableMap<String,String?>? =
        view.getTag(R.id.bridge_adaptive_menu_dynamic) as? MutableMap<String,String?>

    private fun rememberRole(view: View, property: String, role: String?) {
        val old = dynamicRoles(view)
        if (old != null && old.containsKey(property) && old[property] == role) return
        val roles = old ?: linkedMapOf<String,String?>().also {
            view.setTag(R.id.bridge_adaptive_menu_dynamic,it)
        }
        roles[property] = role
    }

    private fun bindSingle(root: View) {
        val dynamic = dynamicRoles(root)
        val marker = root.getTag(R.id.bridge_adaptive_menu_roles) as? CharSequence
        if (marker?.startsWith("bridge-menu:") == true) {
            for (part in marker.toString().removePrefix("bridge-menu:").split(',')) {
                val (prop, role) = part.split('=',limit=2)
                if (dynamic?.containsKey(prop) != true) registerActive(root,prop,role)
            }
        }
        dynamic?.forEach { (prop,role) ->
            if (role != null) registerActive(root,prop,role)
        }
    }

    private fun register(view: View, property: String, role: String) {
        // Native programmatic roles may change while OFF. Remember only inert
        // per-view metadata; no registry, attachment hook, traversal, or drawable read.
        rememberRole(view,property,role)
        if (current == null) return
        registerActive(view,property,role)
    }

    private fun registerActive(view: View, property: String, role: String) {
        if (current == null || owner.get() == null || activity(view.context) !== owner.get()) return
        val map = entries.getOrPut(view) {
            linkedMapOf()
        }
        val slot = map.getOrPut(property) {
            Slot(role,read(view,property)).also {
                if (property=="text" && view.getTag(R.id.bridge_adaptive_menu_busy)==true)
                    it.state.setSuppressed(true)
            }
        }
        if (slot.role != role) {
            slot.role = role
            slot.lastPalette = null
            slot.state.invalidate()
        }
        // Native row rebinds often register one slot repeatedly. Never repaint its siblings.
        if (visible(view)) applySlot(view,property,slot)
    }

    private fun visible(view: View) = view.isAttachedToWindow && view.isShown &&
        view.windowVisibility == View.VISIBLE

    private fun read(view: View, property: String): Any? = when (property) {
        "bg" -> view.background
        "text" -> (view as? TextView)?.textColors
        "hint" -> (view as? TextView)?.hintTextColors
        "icon" -> (view as? ImageView)?.let { ImageViewCompat.getImageTintList(it) }
        "progress" -> (view as? ProgressBar)?.progressDrawable
        "thumb" -> when(view) { is SwitchCompat -> view.thumbDrawable; is SeekBar -> view.thumb; else -> null }
        "track" -> (view as? SwitchCompat)?.trackDrawable
        "check" -> (view as? CompoundButton)?.buttonTintList
        "selector" -> (view as? ListView)?.selector
        "highlight" -> (view as? TextView)?.text
        else -> null
    }

    private fun set(view: View, property: String, value: Any?) {
        when(property) {
            "bg" -> {
                val l=view.paddingLeft; val t=view.paddingTop
                val r=view.paddingRight; val b=view.paddingBottom
                val relative=view.isPaddingRelative
                val start=view.paddingStart; val end=view.paddingEnd
                view.background=value as? Drawable
                if(relative)view.setPaddingRelative(start,t,end,b) else view.setPadding(l,t,r,b)
            }
            "text" -> (view as? TextView)?.let { v -> (value as? ColorStateList)?.let(v::setTextColor) }
            "hint" -> (view as? TextView)?.let { v -> (value as? ColorStateList)?.let(v::setHintTextColor) }
            "icon" -> (view as? ImageView)?.let { ImageViewCompat.setImageTintList(it,value as? ColorStateList) }
            "progress" -> (view as? ProgressBar)?.progressDrawable=value as? Drawable
            "thumb" -> when(view) { is SwitchCompat -> view.thumbDrawable=value as? Drawable;is SeekBar -> view.thumb=value as? Drawable; else -> Unit }
            "track" -> (view as? SwitchCompat)?.trackDrawable=value as? Drawable
            "check" -> (view as? CompoundButton)?.buttonTintList=value as? ColorStateList
            "selector" -> (view as? ListView)?.setSelector(value as? Drawable)
            "highlight" -> (view as? TextView)?.text = value as? CharSequence
            else -> Unit
        }
    }

    private fun applyView(view: View, map: MutableMap<String,Slot>) {
        for ((prop,slot) in map) applySlot(view,prop,slot)
    }

    private fun tint(palette: BridgeAdaptivePalette, role: String): ColorStateList {
        val color = BridgeAdaptiveMenuDrawables.color(palette,role)
        val key = (palette.secondary.toLong() shl 32) xor (color.toLong() and 0xffffffffL)
        return tintCache.getOrPut(key) {
            ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),
                intArrayOf(palette.secondary,color))
        }
    }

    private fun applySlot(view: View, prop: String, slot: Slot) {
        val palette = current
        val state = slot.state
        if (state.isSuppressed || (palette == null && !state.hasApplied)) return
        val observed = read(view,prop)
        when (state.decide(observed, revision, palette != null)) {
            BridgeAdaptiveMenuSlot.Decision.NONE -> return
            BridgeAdaptiveMenuSlot.Decision.RESTORE -> {
                set(view,prop,state.original)
                state.restored(revision)
                slot.lastPalette = null
                return
            }
            BridgeAdaptiveMenuSlot.Decision.UPDATE -> Unit
        }
        val p = palette ?: return
        // The semantic renderer can replace our value with its native/manual value.
        // Only an object we actually installed can be changed in-place.
        val previous = slot.lastPalette.takeIf { state.hasApplied }
        if (prop=="text" && (observed as? ColorStateList)?.defaultColor==0 ||
            prop=="bg" && slot.role=="#ds_settings_key_bg" && observed==null) {
            state.evaluated(revision); return
        }
        if (previous != null && observed === state.applied) {
            if (slot.role.startsWith("#") && observed is Drawable &&
                BridgeAdaptiveMenuDrawables.retint(view.context,slot.role.substring(1),observed,p,previous)) {
                state.evaluated(revision);slot.lastPalette=p;return
            }
            if (prop=="bg" && observed is ColorDrawable && !slot.role.startsWith("#")) {
                val color=BridgeAdaptiveMenuDrawables.color(p,slot.role)
                if (observed.color != color) observed.color=color
                state.evaluated(revision);slot.lastPalette=p;return
            }
            // A revision can change only other roles. Keep the exact existing value.
            if (prop=="highlight" && previous.selected == p.selected ||
                prop!="highlight" && !slot.role.startsWith("#") && prop!="bg" &&
                previous.secondary == p.secondary &&
                BridgeAdaptiveMenuDrawables.color(previous,slot.role) == BridgeAdaptiveMenuDrawables.color(p,slot.role)) {
                state.evaluated(revision);slot.lastPalette=p;return
            }
        }
        val value=if(prop=="highlight") {
            val original=state.original as? android.text.Spanned
            if (original == null) { state.evaluated(revision); return }
            val spans=original.getSpans(0,original.length,android.text.style.BackgroundColorSpan::class.java)
            if(spans.isEmpty()) { state.evaluated(revision); return }
            android.text.SpannableString(original).apply {
                for(span in spans) {
                    removeSpan(span)
                    setSpan(android.text.style.BackgroundColorSpan(p.selected), original.getSpanStart(span),
                        original.getSpanEnd(span), original.getSpanFlags(span))
                }
            }
        } else if(slot.role.startsWith("#"))
            BridgeAdaptiveMenuDrawables.themed(view.context,slot.role.substring(1),p)
        else if(prop=="bg") ColorDrawable(BridgeAdaptiveMenuDrawables.color(p,slot.role))
        else tint(p,slot.role)
        if(value!=null) {
            set(view,prop,value)
            state.commit(read(view,prop),revision)
            slot.lastPalette=p
        } else state.evaluated(revision)
    }

    private fun applyDialog(dialog: Dialog, slot: Slot) {
        val window = dialog.window ?: return
        val decor = window.decorView
        val palette=current
        val state=slot.state
        if (!dialog.isShowing || (palette == null && !state.hasApplied)) {
            return
        }
        val observed=decor.background
        when (state.decide(observed,revision,palette!=null)) {
            BridgeAdaptiveMenuSlot.Decision.NONE -> return
            BridgeAdaptiveMenuSlot.Decision.RESTORE -> {
                window.setBackgroundDrawable(state.original as? Drawable)
                state.restored(revision);slot.lastPalette=null;return
            }
            BridgeAdaptiveMenuSlot.Decision.UPDATE -> Unit
        }
        val p=palette ?: return
        val prior=slot.lastPalette.takeIf { state.hasApplied }
        if (prior!=null && observed===state.applied && observed is Drawable &&
            BridgeAdaptiveMenuDrawables.retint(dialog.context,"ds_dialog_bg",observed,p,prior)) {
            state.evaluated(revision);slot.lastPalette=p;return
        }
        val drawable=BridgeAdaptiveMenuDrawables.themed(dialog.context,"ds_dialog_bg",p)
        if (drawable != null) {
            window.setBackgroundDrawable(drawable)
            state.commit(decor.background,revision)
            slot.lastPalette=p
        } else state.evaluated(revision)
    }

    fun show(dialog: androidx.appcompat.app.AlertDialog): androidx.appcompat.app.AlertDialog {
        dialog.show();bindDialog(dialog);return dialog
    }
    fun show(dialog: android.app.AlertDialog): android.app.AlertDialog {
        dialog.show();bindDialog(dialog);return dialog
    }
}

internal fun androidx.appcompat.app.AlertDialog.Builder.showBridgeAdaptive(): androidx.appcompat.app.AlertDialog =
    BridgeAdaptiveMenus.show(create())
internal fun android.app.AlertDialog.Builder.showBridgeAdaptive(): android.app.AlertDialog =
    BridgeAdaptiveMenus.show(create())
