package com.github.kr328.clash.design

import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.graphics.Typeface
import android.view.FocusFinder
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import android.widget.LinearLayout
import com.github.kr328.clash.design.MainDesign.MainTab
import com.github.kr328.clash.design.MainDesign.Request
import com.github.kr328.clash.design.adapter.dp
import com.github.kr328.clash.design.util.isTelevision
import com.github.kr328.clash.design.util.resolveThemedColor
import com.google.android.material.button.MaterialButton
import java.lang.ref.WeakReference

/*
 * TV-only arrangement of the Home page for [MainDesign]. A 1080p TV is ~960x540dp, so the phone
 * column (power orb above the card) pushed the Profile and Node rows under the bottom nav.
 *
 * TV v6: Yurich-mirror unified home. v4's home was still separate floating cards (a left
 * controls card + a right node card), which Wang rejected as fragmented — and the connect orb
 * was squeezed into a narrow column so he could not find it. This mirrors Yurich Connect TV's
 * main screen: ONE flat panel on the home canvas — a left connection pane (status, node,
 * protocol, wide rectangular connect button, 测速, metrics, message) + a thin vertical
 * divider + a right node-list pane (tabs 节点/设置/日志 above the list) — no left nav rail,
 * no card outlines anywhere. The left pane fits without scrolling; the node list stays fixed
 * and fully visible. Phones never call this.
 */

internal fun MainDesign.applyTvHomeLayout() {
    val content = binding.mainHomeActiveContent
    if (content.childCount < 2) return
    // Already rearranged (the node card moved into this Row on the first call).
    if (binding.mainInlineNodesCard.parent === content) return
    val power = binding.powerStatusGroup
    val pingButton = binding.mainTvPingButton.also { (it.parent as? ViewGroup)?.removeView(it) }

    // The announcement card lives in the same column on the phone; on TV it stays a full-width
    // strip under the two columns, so it moves up one level, right after them.
    val announcement = binding.mainAnnouncementCard
    val outer = content.parent as? ViewGroup
    if (announcement.parent === content && outer != null) {
        content.removeView(announcement)
        outer.addView(announcement, outer.indexOfChild(content) + 1)
    }

    // Header (Yurich): 48dp logo + 24sp title, add + refresh buttons, then a full-width divider.
    // The logo's visibility stays with the branding code (renderBrandHeader); only its size changes.
    val topBar = binding.mainTopBar
    topBar.setPadding(0, topBar.paddingTop, 0, topBar.paddingBottom)
    binding.mainHeaderLogo.layoutParams = LinearLayout.LayoutParams(context.dp(48), context.dp(48)).apply {
        marginEnd = context.dp(12)
    }
    binding.mainHeaderTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
    val addButton = binding.topAddButton
    addButton.layoutParams = LinearLayout.LayoutParams(context.dp(52), context.dp(52))
    // Refresh: re-runs the profile update (the same action as the profile row's update icon).
    val refreshButton = ImageButton(context).apply {
        id = R.id.tv_header_refresh
        layoutParams = LinearLayout.LayoutParams(context.dp(52), context.dp(52)).apply {
            marginStart = context.dp(8)
        }
        setImageResource(R.drawable.ic_baseline_sync)
        imageTintList = ColorStateList.valueOf(
            context.resolveThemedColor(com.google.android.material.R.attr.colorOnSurfaceVariant),
        )
        background = tvRippleBackground()
        contentDescription = context.getString(R.string.profile_force_update)
        isFocusable = true
        setOnClickListener { binding.mainActiveProfileUpdate.performClick() }
    }
    (topBar as ViewGroup).addView(refreshButton)
    if (outer != null) {
        val divider = View(context).apply {
            setBackgroundColor(YURICH_DIVIDER_COLOR)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                context.dp(1),
            )
        }
        outer.addView(divider, outer.indexOfChild(topBar) + 1)
    }

    // Pull the views out of the home card and the power group; the card and the group are
    // discarded, so the left pane sits flat on the canvas like Yurich's. Only the text views
    // move into the left pane — the profile/node rows themselves are not shown on TV v6.
    val card = content.getChildAt(1).takeIf { it !== power } as? ViewGroup ?: return
    fun takeRow(view: View): View {
        (view.parent as? ViewGroup)?.removeView(view)
        return view
    }
    takeRow(binding.mainActiveProfileRow)
    takeRow(binding.mainActiveNodeRow)
    takeRow(binding.mainModeRow)
    takeRow(binding.mainCompanionRow)
    takeRow(binding.mainRoutingRow)
    content.removeView(card)
    val messageLine = takeRow(binding.mainActiveProfileMeta) as TextView
    val nodeNameView = takeRow(binding.mainActiveNodeValue) as TextView

    // Power group: the status label and the connect button move out; the shell (halo/rings/
    // sheen/dome/sweep), the hint and the speed text stay in the detached group, where
    // applyPowerVisuals still drives them harmlessly.
    val statusLabel = binding.mainStatusLabel
    takeRow(statusLabel)
    val powerCard = takeRow(binding.mainPowerCard)
    takeRow(binding.mainPowerShell)
    takeRow(binding.mainPowerHint)
    takeRow(binding.mainSpeed)
    content.removeView(power)

    // Status: shield icon + big bold word (28sp; the colour comes from applyPowerVisuals).
    statusLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
    statusLabel.setTypeface(statusLabel.typeface, Typeface.BOLD)
    statusLabel.setPadding(0, 0, 0, 0)
    val statusIcon = ImageView(context).apply {
        id = R.id.tv_status_icon
        layoutParams = LinearLayout.LayoutParams(context.dp(40), context.dp(40)).apply {
            marginEnd = context.dp(12)
        }
        setImageResource(R.drawable.ic_baseline_vpn_lock)
        imageTintList = ColorStateList.valueOf(0xFF9CAFC1.toInt())
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val statusRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    statusRow.addView(statusIcon)
    statusRow.addView(
        statusLabel,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )

    // Node name (22sp, primary colour, up to 2 lines) + protocol line (20sp secondary).
    nodeNameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
    nodeNameView.maxLines = 2
    nodeNameView.setTextColor(
        context.resolveThemedColor(com.google.android.material.R.attr.colorOnSurface),
    )
    val protocolView = TextView(context).apply {
        id = R.id.tv_node_protocol
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        setTextColor(0xFF9CAFC1.toInt())
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        visibility = View.GONE
    }

    // Connect button: the orb, reshaped into Yurich's wide rectangular button (52dp, radius 8).
    // Its background/text/icon are driven by applyPowerVisuals' TV branch.
    (powerCard as MaterialButton).apply {
        cornerRadius = context.dp(8)
        iconSize = context.dp(24)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
    }

    // 测速 button: same size as the connect button, triggers the picker's ping-all.
    pingButton.visibility = View.VISIBLE
    pingButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
    pingButton.cornerRadius = context.dp(8)
    pingButton.setOnClickListener {
        if (binding.mainInlineNodesCard.visibility != View.VISIBLE) return@setOnClickListener
        binding.mainInlineNodes.proxySheetPingButton.performClick()
    }

    // Message line: the subscription's traffic/expiry line (18sp secondary, up to 3 lines).
    // Tapping it opens Profiles — it is the profile row's remnant on TV v6.
    messageLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
    messageLine.setTextColor(0xFF9CAFC1.toInt())
    messageLine.maxLines = 3
    messageLine.isClickable = true
    messageLine.isFocusable = true
    messageLine.setOnClickListener { request(Request.OpenProfiles) }

    // Left pane (Yurich order): status, node, protocol, connect, 测速, metrics, message.
    // A plain column — it fits without scrolling, so no NestedScrollView.
    fun rowParams(topMarginDp: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = context.dp(topMarginDp) }

    val leftColumn = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }
    leftColumn.addView(statusRow, rowParams(0))
    leftColumn.addView(nodeNameView, rowParams(16))
    leftColumn.addView(protocolView, rowParams(4))
    leftColumn.addView(
        powerCard,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            context.dp(52),
        ).apply { topMargin = context.dp(16) },
    )
    leftColumn.addView(
        pingButton,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            context.dp(52),
        ).apply { topMargin = context.dp(12) },
    )
    // Four metric rows (label left secondary, value right primary, 18sp).
    listOf(
        Triple(R.string.tv_metric_upload, R.id.tv_metric_up, "0 B/s"),
        Triple(R.string.tv_metric_download, R.id.tv_metric_down, "0 B/s"),
        Triple(R.string.tv_metric_duration, R.id.tv_metric_duration, "00:00:00"),
        Triple(R.string.tv_metric_traffic, R.id.tv_metric_traffic, "0 B"),
    ).forEachIndexed { index, (labelRes, valueId, initial) ->
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val label = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(0xFF9CAFC1.toInt())
            setText(labelRes)
        }
        val value = TextView(context).apply {
            id = valueId
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            text = initial
            gravity = Gravity.END
        }
        row.addView(
            label,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        row.addView(
            value,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        leftColumn.addView(row, rowParams(if (index == 0) 16 else 8))
    }
    leftColumn.addView(messageLine, rowParams(16))

    // Duration ticks once a second from when the tunnel came up (see tvConnectedSinceMs).
    val durationView = leftColumn.findViewById<TextView>(R.id.tv_metric_duration)
    val durationHandler = Handler(Looper.getMainLooper())
    val durationTick = object : Runnable {
        override fun run() {
            val since = tvConnectedSinceMs
            durationView?.text = if (since > 0) {
                val s = (System.currentTimeMillis() - since) / 1000
                "%02d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
            } else {
                "00:00:00"
            }
            durationHandler.postDelayed(this, 1000L)
        }
    }
    durationView?.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { durationHandler.post(durationTick) }
        override fun onViewDetachedFromWindow(v: View) { durationHandler.removeCallbacks(durationTick) }
    })

    // Right pane: tabs row (节点/设置/日志) + the flattened node card, filling the rest.
    val tabsRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val nodesTab = MaterialButton(
        context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle,
    ).apply {
        id = View.generateViewId()
        layoutParams = LinearLayout.LayoutParams(0, context.dp(48), 1f)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setText(R.string.tv_tab_nodes)
        setTextColor(0xFFFFFFFF.toInt())
        backgroundTintList = ColorStateList.valueOf(0xFF243039.toInt())
        strokeColor = ColorStateList.valueOf(0xFF29E6F6.toInt())
        strokeWidth = context.dp(2)
        cornerRadius = context.dp(8)
        isFocusable = true
        setOnClickListener { selectMainTab(MainTab.Home) }
    }
    val settingsTab = ImageButton(context).apply {
        id = View.generateViewId()
        layoutParams = LinearLayout.LayoutParams(context.dp(48), context.dp(48)).apply {
            marginStart = context.dp(8)
        }
        setImageResource(R.drawable.ic_baseline_settings)
        imageTintList = ColorStateList.valueOf(0xFF9CAFC1.toInt())
        background = tvRippleBackground()
        contentDescription = context.getString(R.string.settings)
        isFocusable = true
        setOnClickListener { selectMainTab(MainTab.Settings) }
    }
    val logsTab = ImageButton(context).apply {
        id = View.generateViewId()
        layoutParams = LinearLayout.LayoutParams(context.dp(48), context.dp(48)).apply {
            marginStart = context.dp(8)
        }
        setImageResource(R.drawable.ic_baseline_article)
        imageTintList = ColorStateList.valueOf(0xFF9CAFC1.toInt())
        background = tvRippleBackground()
        contentDescription = context.getString(R.string.logs)
        isFocusable = true
        setOnClickListener { request(Request.OpenLogs) }
    }
    tabsRow.addView(nodesTab)
    tabsRow.addView(settingsTab)
    tabsRow.addView(logsTab)

    // Move the inline node card into the horizontal content as the right pane, flattened:
    // no card background, elevation, stroke or radius — the list sits on the flat canvas.
    val nodesCard = binding.mainInlineNodesCard
    (nodesCard.parent as? ViewGroup)?.removeView(nodesCard)
    nodesCard.setCardBackgroundColor(android.graphics.Color.TRANSPARENT)
    nodesCard.cardElevation = 0f
    nodesCard.strokeWidth = 0
    nodesCard.radius = 0f
    // v8: NO visible scrollbar on the node list. v6 kept it visible and non-fading, but
    // Android 9 on this TV has no ScrollBarDrawable in its theme, so every draw crashed
    // in View.onDrawScrollBars() (NullPointerException: ScrollBarDrawable.mutate() on a
    // null object reference). The list is D-pad navigated and needs no scrollbar at all.
    binding.mainInlineNodes.proxySheetNodesList.isVerticalScrollBarEnabled = false
    val rightPane = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }
    rightPane.addView(
        tabsRow,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = context.dp(8) },
    )
    rightPane.addView(
        nodesCard,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f,
        ),
    )

    // Vertical divider between the panes (Yurich: 40dp total, hairline centred).
    val vDivider = View(context).apply {
        setBackgroundColor(YURICH_DIVIDER_COLOR)
        layoutParams = LinearLayout.LayoutParams(context.dp(1), ViewGroup.LayoutParams.MATCH_PARENT).apply {
            marginStart = context.dp(20)
            marginEnd = context.dp(20)
        }
    }

    content.orientation = LinearLayout.HORIZONTAL
    content.gravity = Gravity.CENTER_VERTICAL
    // Centre the two panes in the space below the top bar.
    binding.mainHomePage.isFillViewport = true
    (content.layoutParams as? LinearLayout.LayoutParams)?.let {
        content.layoutParams = LinearLayout.LayoutParams(it.width, 0, 1f).apply {
            topMargin = context.dp(36)
        }
    }
    // Yurich's 4:7 split — left connection pane, right node list.
    content.addView(
        leftColumn,
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 4f),
    )
    content.addView(vDivider)
    content.addView(
        rightPane,
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 7f),
    )

    // Focus order: header → connect → 测速 → message → tabs → segments → list; RIGHT enters
    // the right pane at the tabs, LEFT returns to the left pane's connect button.
    val nodesList = binding.mainInlineNodes.proxySheetNodesList
    addButton.nextFocusDownId = binding.mainPowerCard.id
    addButton.nextFocusRightId = refreshButton.id
    refreshButton.nextFocusLeftId = addButton.id
    refreshButton.nextFocusDownId = binding.mainPowerCard.id
    binding.mainPowerCard.nextFocusUpId = refreshButton.id
    binding.mainPowerCard.nextFocusDownId = pingButton.id
    binding.mainPowerCard.nextFocusRightId = nodesTab.id
    pingButton.nextFocusUpId = binding.mainPowerCard.id
    pingButton.nextFocusDownId = messageLine.id
    pingButton.nextFocusRightId = nodesTab.id
    messageLine.nextFocusUpId = pingButton.id
    messageLine.nextFocusDownId = announcement.id
    messageLine.nextFocusRightId = nodesTab.id
    announcement.nextFocusUpId = messageLine.id
    nodesTab.nextFocusUpId = pingButton.id
    nodesTab.nextFocusLeftId = pingButton.id
    nodesTab.nextFocusRightId = settingsTab.id
    settingsTab.nextFocusUpId = pingButton.id
    settingsTab.nextFocusLeftId = nodesTab.id
    settingsTab.nextFocusRightId = logsTab.id
    logsTab.nextFocusUpId = pingButton.id
    logsTab.nextFocusLeftId = settingsTab.id
    // LEFT from the node list comes back to the connect button (the row's own
    // nextFocusLeftId covers a focused row; this covers focus on the list itself).
    nodesList.nextFocusLeftId = binding.mainPowerCard.id
    nodesList.setOnKeyListener { _, keyCode, event ->
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && event.action == KeyEvent.ACTION_DOWN) {
            binding.mainPowerCard.requestFocus()
            true
        } else {
            false
        }
    }
    // List Up/Down centers the focused row (Yurich): when focus lands on a node row, scroll
    // so it sits in the middle of the visible list. Posted, so it runs after the list's own
    // bring-into-view scroll.
    binding.root.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
        if (newFocus == null || !isInside(newFocus, nodesList)) return@addOnGlobalFocusChangeListener
        val holder = nodesList.findContainingViewHolder(newFocus)
            ?: return@addOnGlobalFocusChangeListener
        val lm = nodesList.layoutManager as? LinearLayoutManager
            ?: return@addOnGlobalFocusChangeListener
        val pos = holder.bindingAdapterPosition
        if (pos == RecyclerView.NO_POSITION) return@addOnGlobalFocusChangeListener
        val rowHeight = newFocus.height.takeIf { it > 0 }
            ?: return@addOnGlobalFocusChangeListener
        val offset = (nodesList.height - rowHeight) / 2
        if (offset <= 0) return@addOnGlobalFocusChangeListener
        nodesList.post { lm.scrollToPositionWithOffset(pos, offset) }
    }
}

/** Yurich Connect TV's divider grey (#303942): the hairline between header/content and panes. */
private val YURICH_DIVIDER_COLOR = 0xFF303942.toInt()

/**
 * Profiles header on TV: "Add subscription" and "Update" split the row evenly, so each sits over
 * one column of the two-up card grid (the phone's 1.4 : 1 left a wide pill beside a short one).
 */
internal fun MainDesign.applyTvProfilesHeader() {
    listOf(binding.profilesTabAdd, binding.profilesTabUpdate).forEach { button ->
        (button.layoutParams as? LinearLayout.LayoutParams)?.let {
            it.weight = 1f
            button.layoutParams = it
        }
    }
}

/**
 * Nothing sits below the tab pages on TV (the nav is a rail on the left), so DOWN on a page's last
 * row stays put instead of the default search sliding sideways into the rail. The focused row
 * still keeps the page's bottom padding clear of the screen edge (NestedScrollView alone parked
 * the last row flush against it, cut off by the overscan).
 */
internal fun MainDesign.applyTvPageFocusMargins() {
    val bottomSpace = context.resources.getDimensionPixelSize(R.dimen.main_bottom_nav_reserved_space)
    listOf(binding.mainRoutingPage, binding.mainOperatorPage, binding.mainSettingsPage).forEach { page ->
        page.bottomFocusInset = bottomSpace
        page.focusDownExit = { page.findFocus() }
    }
    // The Operator page has no title row above its card, which put the card against the top edge
    // (inside the TV overscan) while the other tabs start lower; line it up with their content.
    (binding.mainOperatorPage.getChildAt(0) as? ViewGroup)?.let {
        it.setPadding(it.paddingLeft, context.dp(28), it.paddingRight, it.paddingBottom)
    }
}

/**
 * TV: the bottom nav becomes a vertical rail at the very left edge, spanning the full
 * height, and the tab pages move right of it. TV v3: full-height (it used to be a short
 * vertically-centred pill floating mid-screen), wider, with taller items and bigger
 * icons/labels so it reads from the couch. The items, their IDs and click wiring stay
 * the same; only their arrangement and D-pad links change ([wireRailFocus]).
 * Phones never call this.
 */
internal fun MainDesign.applyTvNavigationRail() {
    val res = context.resources
    val railWidth = res.getDimensionPixelSize(R.dimen.tv_nav_rail_width)
    val card = binding.mainBottomNavCard
    card.layoutParams = CoordinatorLayout.LayoutParams(railWidth, ViewGroup.LayoutParams.MATCH_PARENT).apply {
        gravity = Gravity.START or Gravity.TOP
        // Full-height rail: a small overscan-safe margin top/bottom, no centring.
        topMargin = res.getDimensionPixelSize(R.dimen.main_bottom_nav_bottom_margin)
        bottomMargin = topMargin
    }
    val column = card.getChildAt(0) as? LinearLayout ?: return
    column.orientation = LinearLayout.VERTICAL
    column.layoutParams = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.CENTER_VERTICAL,
    )
    column.setPadding(context.dp(6), context.dp(8), context.dp(6), context.dp(8))
    val itemHeight = res.getDimensionPixelSize(R.dimen.tv_nav_rail_item_height)
    for (i in 0 until column.childCount) {
        val item = column.getChildAt(i)
        item.layoutParams =
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, itemHeight).apply {
                if (i > 0) topMargin = context.dp(8)
            }
        // Bigger icon + label so the rail reads from the couch.
        (item as? ViewGroup)?.let { group ->
            (group.getChildAt(0) as? ImageView)?.let {
                it.layoutParams = LinearLayout.LayoutParams(context.dp(28), context.dp(28))
            }
            (group.getChildAt(1) as? TextView)?.let {
                it.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            }
        }
    }

    (binding.mainPager.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
        it.marginStart = railWidth + res.getDimensionPixelSize(R.dimen.tv_nav_rail_gap)
        binding.mainPager.layoutParams = it
    }
    // Each page painted its own canvas, which now starts right of the rail and left a hard seam
    // against the root's; the root's single canvas shows through instead.
    MainTab.values().forEach { pageForMainTab(it).background = null }

    binding.root.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
        val tab = currentTab ?: return@addOnGlobalFocusChangeListener
        if (newFocus != null && !isRailItem(newFocus) && isInside(newFocus, pageForMainTab(tab))) {
            tvContentFocus[tab] = WeakReference(newFocus)
        }
        scheduleRailTabSwitch(newFocus)
        updateRailFocusability(tab)
    }
}

/** How long focus has to rest on a rail item before its tab opens (fast UP/DOWN skips past). */
private const val RAIL_SETTLE_MS = 300L

/**
 * Google TV style: resting on a rail item opens its tab, so the content beside the rail always
 * belongs to the highlighted item. The switch waits for focus to settle, so walking the rail
 * quickly doesn't page through every tab on the way.
 */
private fun MainDesign.scheduleRailTabSwitch(focused: View?) {
    tvRailSwitch?.let(binding.root::removeCallbacks)
    tvRailSwitch = null
    val tab = focused?.let(::railTabOf) ?: return
    if (tab == currentTab) return
    val switch = Runnable {
        tvRailSwitch = null
        if (binding.root.findFocus() === focused && currentTab != tab) selectMainTab(tab)
    }
    tvRailSwitch = switch
    binding.root.postDelayed(switch, RAIL_SETTLE_MS)
}

/** RIGHT before the settle delay ran: open the focused item's tab at once, then enter it. */
private fun MainDesign.openRailTabNow(item: View) {
    tvRailSwitch?.let(binding.root::removeCallbacks)
    tvRailSwitch = null
    val tab = railTabOf(item) ?: return
    if (tab != currentTab) selectTab(tab)
}

/**
 * Rail D-pad: UP/DOWN walk the visible items (the ends stay put) and open the item's tab once focus
 * rests on it, LEFT stays put, RIGHT goes into that tab's content, to the control it last had.
 */
internal fun MainDesign.wireRailFocus(visible: List<View>) {
    visible.forEachIndexed { i, view ->
        view.nextFocusUpId = visible[(i - 1).coerceAtLeast(0)].id
        view.nextFocusDownId = visible[(i + 1).coerceAtMost(visible.lastIndex)].id
        view.nextFocusLeftId = view.id
        view.nextFocusRightId = view.id
        view.setOnKeyListener { _, keyCode, event ->
            if (keyCode != KeyEvent.KEYCODE_DPAD_RIGHT) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_DOWN) {
                openRailTabNow(view)
                focusCurrentTabContent()
            }
            true
        }
    }
}

/**
 * While the D-pad is in the content, only the current tab's rail item takes focus, so LEFT from the
 * content's left edge always lands on the tab the user is on (the nearest-by-geometry search would
 * pick whichever item happened to be level with the focused row). Inside the rail every visible
 * item is focusable again so UP/DOWN can move between them.
 */
internal fun MainDesign.updateRailFocusability(current: MainTab) {
    val focused = binding.root.findFocus()
    val inRail = focused != null && isRailItem(focused)
    activeTabs.forEach { tab ->
        val nav = navForMainTab(tab)
        if (nav !== focused) nav.isFocusable = inRail || tab == current
    }
}

internal fun MainDesign.focusCurrentTabContent(): Boolean {
    val tab = currentTab ?: return false
    val page = pageForMainTab(tab)
    tvContentFocus[tab]?.get()
        ?.takeIf { it.isShown && it.isFocusable && isInside(it, page) }
        ?.let { if (it.requestFocus()) return true }
    if (tab == MainTab.Home) {
        val target = if (binding.mainHomeActiveContent.visibility == View.VISIBLE) {
            binding.mainPowerCard
        } else {
            binding.mainEmptyAddButton
        }
        if (target.requestFocus()) return true
    }
    val group = page as? ViewGroup ?: return false
    return FocusFinder.getInstance().findNextFocus(group, null, View.FOCUS_DOWN)?.requestFocus() == true
}

private fun MainDesign.isRailItem(view: View): Boolean = railTabOf(view) != null

private fun MainDesign.railTabOf(view: View): MainTab? =
    MainTab.values().firstOrNull { navForMainTab(it) === view }

private fun isInside(view: View, ancestor: View): Boolean {
    var v: View? = view
    while (v != null) {
        if (v === ancestor) return true
        v = v.parent as? View
    }
    return false
}

/**
 * TV empty Home (no subscription yet): the welcome sits in the middle of the screen, with
 * "Add subscription" and "Remote control" as two large buttons side by side (the remote is how a
 * fresh TV usually gets its first subscription). Focus starts on "Add subscription"
 * (requestInitialHomeFocus).
 */
internal fun MainDesign.applyTvEmptyState() {
    binding.mainHomePage.isFillViewport = true
    (binding.profileSection.layoutParams as? LinearLayout.LayoutParams)?.let {
        binding.profileSection.layoutParams = LinearLayout.LayoutParams(it.width, 0, 1f).apply {
            topMargin = it.topMargin
        }
    }
    val state = binding.mainHomeEmptyState
    state.layoutParams = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.CENTER,
    )

    val add = binding.mainEmptyAddButton
    val remote = binding.mainCompanionEmptyButton
    val index = state.indexOfChild(add)
    if (index < 0 || remote.parent !== state) return
    state.removeView(add)
    state.removeView(remote)
    val res = context.resources
    val width = res.getDimensionPixelSize(R.dimen.tv_empty_button_width)
    val height = res.getDimensionPixelSize(R.dimen.tv_empty_button_height)
    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        clipChildren = false
        clipToPadding = false
    }
    row.addView(add, LinearLayout.LayoutParams(width, height))
    row.addView(remote, LinearLayout.LayoutParams(width, height).apply { marginStart = context.dp(20) })
    state.addView(
        row,
        index,
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(36)
        },
    )
    listOf(add, remote).forEach {
        it.minWidth = 0
        it.cornerRadius = height / 2
        it.iconSize = context.dp(24)
        it.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
    }
    remote.setIconResource(R.drawable.ic_baseline_tv)
    remote.nextFocusRightId = remote.id
}

/**
 * Lands the D-pad on the power orb once the Home shows its active state. The first focus request
 * at startup runs before the profiles load (the empty state is still up), so on TV it is repeated
 * here when the active content appears and nothing else holds focus yet.
 */
internal fun MainDesign.focusPowerOrbIfIdle() {
    if (binding.mainHomeActiveContent.visibility != View.VISIBLE) return
    val focused = binding.root.findFocus()
    // A container (the pager's list, the page itself) holding focus is not a place the user chose.
    val idle = focused == null || focused === binding.mainEmptyAddButton || focused is ViewGroup &&
        (focused is RecyclerView || focused === binding.mainHomePage || focused === binding.mainPager)
    if (!idle) return
    binding.mainPowerCard.post { binding.mainPowerCard.requestFocus() }
}

/**
 * A TV is for "connect, pick a node, watch": the rule editors, proxy chain and config tools (all
 * typing and YAML) stay hidden until "Advanced tools on TV" is switched on. Phones never hide them.
 */
internal fun MainDesign.tvHidesAdvancedTools(): Boolean =
    context.isTelevision() && !uiStore.tvAdvancedTools

/**
 * TV Settings tab: the "Advanced tools on TV" switch, and an "App Routing" entry for when the
 * Routing tab is gone (without the advanced tools App Routing was all it still offered). Switching
 * brings the Routing tab back on the rail at once.
 */
internal fun MainDesign.applyTvSettingsEntries() {
    // Schemes & HWID has no copy buttons on a TV (no clipboard), so its summary doesn't promise them.
    binding.mainSettingsIdentitySummary.setText(R.string.main_open_subscription_identity_summary_tv)
    val toolsCard = binding.mainSettingsTvToolsCard
    toolsCard.visibility = View.VISIBLE
    toolsCard.setOnClickListener {
        uiStore.tvAdvancedTools = !uiStore.tvAdvancedTools
        reconcileTabsForBrand()
        renderTvSettingsEntries()
        // Rebuilding the pager detaches the page under the focus; keep it on the switch.
        toolsCard.post { toolsCard.requestFocus() }
    }
    renderTvSettingsEntries()
    buildTvPickerSettingsRows()
    moveTvModeAndCompanionRows()
}

internal fun MainDesign.renderTvSettingsEntries() {
    binding.mainSettingsTvToolsSwitch.isChecked = uiStore.tvAdvancedTools
    binding.mainSettingsAppRoutingCard.visibility =
        if (MainTab.Routing in activeTabs) View.GONE else View.VISIBLE
}

/** A fresh borderless-ripple drawable (for code-built icon buttons and settings rows). */
private fun MainDesign.tvRippleBackground(): Drawable? {
    val value = TypedValue()
    return if (context.theme.resolveAttribute(
            androidx.appcompat.R.attr.selectableItemBackgroundBorderless, value, true,
        )
    ) {
        ContextCompat.getDrawable(context, value.resourceId)
    } else {
        null
    }
}

/**
 * TV v6 Settings tab: the picker's sort / filter / layout controls live here as rows (the
 * picker's own button strip is hidden on TV), plus a 规则 row to the routing hub. Each row
 * drives the hidden picker button via performClick, so the picker's own cycle/persist/
 * re-render logic runs unchanged; the value label mirrors the button's text.
 */
private fun MainDesign.buildTvPickerSettingsRows() {
    // Built once (applyTvSettingsEntries runs in init; guard against a second call).
    if (binding.root.findViewById<View>(R.id.tv_settings_sort_value) != null) return
    val settingsList = binding.mainSettingsPage.getChildAt(0) as? ViewGroup ?: return
    fun settingsRow(
        iconRes: Int,
        titleRes: Int,
        valueId: Int?,
        rowId: Int = View.generateViewId(),
        onClick: () -> Unit,
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            id = rowId
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            background = tvRippleBackground()
            setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(12))
            minimumHeight = context.dp(56)
        }
        val icon = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(context.dp(24), context.dp(24))
            setImageResource(iconRes)
            imageTintList = ColorStateList.valueOf(0xFF9CAFC1.toInt())
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val title = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = context.dp(16)
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setText(titleRes)
        }
        row.addView(icon)
        row.addView(title)
        if (valueId != null) {
            val value = TextView(context).apply {
                id = valueId
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setTextColor(0xFF9CAFC1.toInt())
                gravity = Gravity.END
            }
            row.addView(value)
        }
        row.setOnClickListener { onClick() }
        return row
    }
    val picker = binding.mainInlineNodes
    settingsList.addView(settingsRow(
        R.drawable.ic_baseline_swap_vert,
        R.string.profile_proxy_sort,
        R.id.tv_settings_sort_value,
    ) {
        picker.proxySheetSortButton.performClick()
        updateTvPickerSettingsRows()
    })
    settingsList.addView(settingsRow(
        R.drawable.ic_baseline_filter_list,
        R.string.profile_proxy_filter,
        R.id.tv_settings_filter_value,
        R.id.tv_settings_filter_row,
    ) {
        picker.proxySheetFilterButton.performClick()
        updateTvPickerSettingsRows()
    })
    settingsList.addView(settingsRow(
        R.drawable.ic_view_tabs,
        R.string.tv_picker_layout,
        R.id.tv_settings_layout_value,
    ) {
        picker.proxySheetLayoutButton.performClick()
        updateTvPickerSettingsRows()
    })
    settingsList.addView(settingsRow(
        R.drawable.ic_mode_rule,
        R.string.nav_routing,
        null,
    ) {
        request(Request.OpenRouting)
    })
    updateTvPickerSettingsRows()
}

/**
 * TV v6: the mode switch and the remote-control row live on the Home card on phones; on TV
 * the Home is a Yurich two-pane, so they move to the end of the Settings page. Their wiring
 * (mode segment listener, remote-control onClick) survives reparenting.
 */
private fun MainDesign.moveTvModeAndCompanionRows() {
    val settingsList = binding.mainSettingsPage.getChildAt(0) as? ViewGroup ?: return
    listOf(binding.mainModeRow, binding.mainCompanionRow).forEach { row ->
        (row.parent as? ViewGroup)?.removeView(row)
        settingsList.addView(
            row,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = context.dp(12) },
        )
    }
}

/** Refreshes the Settings rows' sort/filter/layout values from the picker's hidden buttons. */
internal fun MainDesign.updateTvPickerSettingsRows() {
    if (!context.isTelevision()) return
    val root = binding.root
    root.findViewById<TextView>(R.id.tv_settings_sort_value)?.text =
        binding.mainInlineNodes.proxySheetSortButton.text
    root.findViewById<TextView>(R.id.tv_settings_filter_value)?.text =
        binding.mainInlineNodes.proxySheetFilterButton.text
    root.findViewById<TextView>(R.id.tv_settings_layout_value)?.text =
        binding.mainInlineNodes.proxySheetLayoutButton.text
}
