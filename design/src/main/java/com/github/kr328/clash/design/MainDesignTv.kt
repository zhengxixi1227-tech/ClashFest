package com.github.kr328.clash.design

import android.util.TypedValue
import android.graphics.Typeface
import android.view.FocusFinder
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.recyclerview.widget.RecyclerView
import android.widget.LinearLayout
import com.github.kr328.clash.design.MainDesign.MainTab
import com.github.kr328.clash.design.adapter.dp
import com.github.kr328.clash.design.util.isTelevision
import com.github.kr328.clash.design.util.tvFocusRingInside
import java.lang.ref.WeakReference

/*
 * TV-only arrangement of the Home page for [MainDesign]. A 1080p TV is ~960x540dp, so the phone
 * column (power orb above the card) pushed the Profile and Node rows under the bottom nav.
 *
 * TV v4: Yurich-mirror unified home. v3's two-column home was still separate floating cards
 * (a left controls card + a right node card), which Wang rejected as fragmented — and the
 * connect orb was squeezed into a narrow column so he could not find it. This mirrors
 * Yurich Connect TV's main screen: ONE flat panel on the home canvas — a left connection
 * pane (status, profile, node, big connect, mode, speed, test) + a thin vertical divider +
 * a right node-list pane — no card outlines anywhere. The left pane scrolls internally
 * when its rows + the big orb exceed the viewport; the node list stays fixed and fully
 * visible. Phones never call this.
 */

internal fun MainDesign.applyTvHomeLayout() {
    val content = binding.mainHomeActiveContent
    if (content.childCount < 2) return
    // Already rearranged (the node card moved into this Row on the first call).
    if (binding.mainInlineNodesCard.parent === content) return
    val power = binding.powerStatusGroup
    val pingButton = binding.mainTvPingButton

    // The announcement card lives in the same column on the phone; on TV it stays a full-width
    // strip under the two columns, so it moves up one level, right after them.
    val announcement = binding.mainAnnouncementCard
    val outer = content.parent as? ViewGroup
    if (announcement.parent === content && outer != null) {
        content.removeView(announcement)
        outer.addView(announcement, outer.indexOfChild(content) + 1)
    }

    // Thin divider under the header, like Yurich's (icon/title row, divider, then content).
    if (outer != null) {
        val topBar = binding.mainTopBar
        val divider = View(context).apply {
            setBackgroundColor(YURICH_DIVIDER_COLOR)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                context.dp(1),
            ).apply {
                marginStart = context.dp(20)
                marginEnd = context.dp(20)
                topMargin = context.dp(8)
                bottomMargin = context.dp(8)
            }
        }
        outer.addView(divider, outer.indexOfChild(topBar) + 1)
    }

    // Pull the rows out of the home card (its dividers stay behind); the card itself is
    // discarded, so the rows sit flat on the canvas like Yurich's.
    val card = content.getChildAt(1).takeIf { it !== power } as? ViewGroup ?: return
    fun takeRow(view: View): View {
        (view.parent as? ViewGroup)?.removeView(view)
        return view
    }
    val profileRow = takeRow(binding.mainActiveProfileRow)
    val nodeRow = takeRow(binding.mainActiveNodeRow)
    val modeRow = takeRow(binding.mainModeRow)
    val companionRow = takeRow(binding.mainCompanionRow)
    val routingRow = takeRow(binding.mainRoutingRow)
    content.removeView(card)

    // Power group: status label, orb shell, hint, speed. The hint ("tap to connect /
    // disconnect") was never shown; on TV it labels the big connect button.
    val statusLabel = binding.mainStatusLabel
    val powerShell = binding.mainPowerShell
    val powerHint = binding.mainPowerHint
    val speedText = binding.mainSpeed
    takeRow(statusLabel)
    takeRow(powerShell)
    takeRow(powerHint)
    takeRow(speedText)
    content.removeView(power)
    powerHint.visibility = View.VISIBLE
    // Yurich's status label is big and bold; the chip keeps its background.
    statusLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
    statusLabel.setTypeface(statusLabel.typeface, Typeface.BOLD)

    content.removeView(pingButton)

    // Left pane, Yurich order: status, profile, node, big connect, mode, speed, test.
    // Rows are flat (no card), separated by small gaps. The pane scrolls internally when
    // the rows + the big orb exceed the viewport height.
    fun rowParams(topMarginDp: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = context.dp(topMarginDp) }

    val leftColumn = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }
    leftColumn.addView(statusLabel, rowParams(0))
    leftColumn.addView(profileRow, rowParams(12))
    leftColumn.addView(nodeRow, rowParams(8))
    // Big connect: orb + hint, centred.
    val connectBlock = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        clipChildren = false
        clipToPadding = false
    }
    connectBlock.addView(
        powerShell,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )
    connectBlock.addView(
        powerHint,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = context.dp(8) },
    )
    leftColumn.addView(connectBlock, rowParams(16))
    leftColumn.addView(modeRow, rowParams(12))
    leftColumn.addView(
        speedText,
        rowParams(8).apply { gravity = Gravity.CENTER_HORIZONTAL },
    )
    pingButton.visibility = View.VISIBLE
    pingButton.setOnClickListener {
        if (binding.mainInlineNodesCard.visibility != View.VISIBLE) return@setOnClickListener
        binding.mainInlineNodes.proxySheetPingButton.performClick()
    }
    leftColumn.addView(
        pingButton,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            context.dp(56),
        ).apply { topMargin = context.dp(12) },
    )
    leftColumn.addView(companionRow, rowParams(8))
    leftColumn.addView(routingRow, rowParams(8))

    // The rows fill the pane edge to edge, so their focus ring goes inside them (outside, it
    // crossed the pane's edge on the left).
    listOf(
        binding.mainCompanionRow,
        binding.mainRoutingRow,
        binding.mainActiveProfileRow,
        binding.mainActiveNodeRow,
    ).forEach { it.tvFocusRingInside() }

    val leftPane = androidx.core.widget.NestedScrollView(context).apply {
        isFillViewport = true
        isFocusable = false
        clipChildren = false
        clipToPadding = false
        addView(
            leftColumn,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    // Move the inline node card into the horizontal content as the right pane, flattened:
    // no card background, elevation, stroke or radius — the list sits on the flat canvas.
    val nodesCard = binding.mainInlineNodesCard
    (nodesCard.parent as? ViewGroup)?.removeView(nodesCard)
    nodesCard.setCardBackgroundColor(android.graphics.Color.TRANSPARENT)
    nodesCard.cardElevation = 0f
    nodesCard.strokeWidth = 0
    nodesCard.radius = 0f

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
        content.layoutParams = LinearLayout.LayoutParams(it.width, 0, 1f)
    }
    // Yurich's 4:7 split — left connection pane, right node list.
    content.addView(
        leftPane,
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 4f),
    )
    content.addView(vDivider)
    content.addView(
        nodesCard,
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 7f),
    )

    // Focus order (Yurich: top-to-bottom in the left pane, RIGHT into the node list,
    // LEFT back to the rail or the left pane).
    val nodesList = binding.mainInlineNodes.proxySheetNodesList
    val railHome = binding.mainNavHome
    // Left pane, top to bottom: profile -> node -> orb -> mode toggle -> 测速 -> companion -> routing.
    binding.mainActiveProfileRow.nextFocusUpId = binding.mainActiveProfileRow.id
    binding.mainActiveProfileRow.nextFocusDownId = binding.mainActiveNodeRow.id
    binding.mainActiveProfileRow.nextFocusLeftId = railHome.id
    binding.mainActiveNodeRow.nextFocusUpId = binding.mainActiveProfileRow.id
    binding.mainActiveNodeRow.nextFocusDownId = binding.mainPowerCard.id
    binding.mainActiveNodeRow.nextFocusLeftId = railHome.id
    binding.mainActiveNodeRow.nextFocusRightId = nodesList.id
    binding.mainPowerCard.nextFocusUpId = binding.mainActiveNodeRow.id
    binding.mainPowerCard.nextFocusDownId = binding.mainModeRule.id
    binding.mainPowerCard.nextFocusLeftId = railHome.id
    binding.mainPowerCard.nextFocusRightId = nodesList.id
    binding.mainModeRule.nextFocusUpId = binding.mainPowerCard.id
    binding.mainModeRule.nextFocusDownId = pingButton.id
    binding.mainModeRule.nextFocusLeftId = railHome.id
    binding.mainModeRule.nextFocusRightId = binding.mainModeGlobal.id
    binding.mainModeGlobal.nextFocusUpId = binding.mainPowerCard.id
    binding.mainModeGlobal.nextFocusDownId = pingButton.id
    binding.mainModeGlobal.nextFocusLeftId = binding.mainModeRule.id
    binding.mainModeGlobal.nextFocusRightId = nodesList.id
    pingButton.nextFocusUpId = binding.mainModeRule.id
    pingButton.nextFocusDownId = binding.mainCompanionRow.id
    pingButton.nextFocusLeftId = railHome.id
    pingButton.nextFocusRightId = nodesList.id
    binding.mainCompanionRow.nextFocusUpId = pingButton.id
    binding.mainCompanionRow.nextFocusDownId = binding.mainRoutingRow.id
    binding.mainCompanionRow.nextFocusLeftId = railHome.id
    binding.mainCompanionRow.nextFocusRightId = nodesList.id
    binding.mainRoutingRow.nextFocusUpId = binding.mainCompanionRow.id
    binding.mainRoutingRow.nextFocusDownId = binding.mainRoutingRow.id
    binding.mainRoutingRow.nextFocusLeftId = railHome.id
    binding.mainRoutingRow.nextFocusRightId = nodesList.id
    // LEFT from the node list comes back to the left pane's node row (the key listener
    // catches it from a focused row; the id covers focus sitting on the list itself).
    nodesList.nextFocusLeftId = binding.mainActiveNodeRow.id
    nodesList.setOnKeyListener { _, keyCode, event ->
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && event.action == KeyEvent.ACTION_DOWN) {
            binding.mainActiveNodeRow.requestFocus()
            true
        } else {
            false
        }
    }
    // DOWN from the orb goes to the mode toggle.
    binding.mainPowerCard.setOnKeyListener { _, keyCode, event ->
        if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN -> binding.mainModeRule.requestFocus()
            else -> false
        }
    }
    // DOWN from the 测速 button goes to the announcement strip when there is one,
    // otherwise stays put.
    pingButton.setOnKeyListener { _, keyCode, event ->
        keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN &&
            focusAnnouncementOrStay()
    }
    // RIGHT from the profile row goes into the node list (not up to the "+" button).
    // The profile row's own action buttons sit inside it, so they are linked explicitly both ways.
    binding.mainActiveProfileRow.nextFocusRightId = binding.mainActiveProfileUpdate.id
    binding.mainActiveProfileUpdate.nextFocusLeftId = binding.mainActiveProfileRow.id
    binding.mainActiveProfileUpdate.nextFocusRightId = nodesList.id
    binding.mainActiveProfileSupport.nextFocusLeftId = binding.mainActiveProfileUpdate.id
    binding.mainActiveProfileSupport.nextFocusRightId = nodesList.id
    // The support button comes and goes with the brand; RIGHT from Update follows it.
    binding.mainActiveProfileActions.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        val support = binding.mainActiveProfileSupport
        binding.mainActiveProfileUpdate.nextFocusRightId =
            if (support.visibility == View.VISIBLE) support.id else nodesList.id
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

private fun MainDesign.focusAnnouncementOrStay(): Boolean {
    val announcement = binding.mainAnnouncementCard
    if (announcement.isShown) announcement.requestFocus()
    return true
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
}

internal fun MainDesign.renderTvSettingsEntries() {
    binding.mainSettingsTvToolsSwitch.isChecked = uiStore.tvAdvancedTools
    binding.mainSettingsAppRoutingCard.visibility =
        if (MainTab.Routing in activeTabs) View.GONE else View.VISIBLE
}
