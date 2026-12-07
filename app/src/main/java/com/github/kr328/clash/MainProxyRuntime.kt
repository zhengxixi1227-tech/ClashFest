package com.github.kr328.clash

import com.github.kr328.clash.common.log.Log
import com.github.kr328.clash.common.util.StandalonePing
import com.github.kr328.clash.core.model.Proxy
import com.github.kr328.clash.core.model.ProxyGroup
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.design.MainDesign
import com.github.kr328.clash.design.util.showExceptionToast
import com.github.kr328.clash.remote.StatusClient
import com.github.kr328.clash.service.model.Profile
import com.github.kr328.clash.service.model.ProxyGroupPreviewRow
import com.github.kr328.clash.service.remote.IProxyDelayObserver
import com.github.kr328.clash.util.TunnelModeApplier
import com.github.kr328.clash.util.withClash
import com.github.kr328.clash.util.withProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.*
import java.util.concurrent.atomic.AtomicInteger

/**
 * Engine-side proxy plumbing for [MainActivity]: service status snapshots, waiting for the
 * engine to load a profile, tunnel-mode normalisation, GLOBAL-selection safety, per-proxy and
 * single-node health checks (including the offline TCP ping fallback), lazy group warmup and
 * runtime group-tree queries.
 */
internal class MainProxyRuntime(private val activity: MainActivity) {
    companion object {
        /** Mythaia's speed-test target: handshake-dial this host:port, no HTTP. */
        private const val HANDSHAKE_TARGET = "captive.apple.com:80"
        /** Mythaia's per-proxy handshake timeout (10s). */
        private const val HANDSHAKE_TIMEOUT_MS = 10_000
    }

    private val design: MainDesign?
        get() = activity.mainDesign

    private val uiStore
        get() = activity.mainUiStore

    private val clashRunning: Boolean
        get() = activity.isClashRunning

    /** Incremented on each [onProfileLoaded] — used to await post-load selector patches. */
    internal val profileLoadEpoch = AtomicInteger(0)

    internal fun normalizeTunnelMode(mode: TunnelState.Mode): TunnelState.Mode =
        TunnelModeApplier.normalize(mode)

    internal fun parseTunnelMode(name: String): TunnelState.Mode? =
        TunnelModeApplier.parse(name)

    internal fun resolveStatusSnapshot(): StatusClient.StatusSnapshot =
        runCatching { StatusClient(activity).statusSnapshot() }
            .getOrDefault(StatusClient.StatusSnapshot(clashRunning, null))

    /** Wait until the core has proxy groups (profile loaded), up to ~7s. */
    internal suspend fun waitForProxyEngineReady() {
        repeat(35) {
            val ok = runCatching {
                withClash { queryProxyGroupNames(false).isNotEmpty() }
            }.getOrDefault(false)
            if (ok) return
            delay(200L)
        }
    }

    /**
     * [com.github.kr328.clash.service.clash.module.ConfigurationModule] runs
     * [Clash.patchSelector] in applyPostLoad then sends PROFILE_LOADED, which increments
     * [profileLoadEpoch]. The JNI snapshot can still show the YAML-default `now` right after
     * [waitForProxyEngineReady]; we wait for that post-load hop before the first dashboard fetch.
     */
    internal suspend fun waitForProfileLoadEpochAfter(snapshot: Int, timeoutMs: Long = 3000L) {
        if (profileLoadEpoch.get() > snapshot) return
        withTimeoutOrNull(timeoutMs) {
            while (profileLoadEpoch.get() <= snapshot) {
                delay(15L)
            }
        }
    }

    private fun isAutoProxyGroup(name: String, group: ProxyGroup): Boolean {
        if (group.type == Proxy.Type.URLTest ||
            group.type == Proxy.Type.Fallback ||
            group.type == Proxy.Type.LoadBalance
        ) {
            return true
        }

        val normalized = name.lowercase(Locale.ROOT)
        return normalized.contains("auto") ||
            normalized.contains("url-test") ||
            normalized.contains("best") ||
            normalized.contains("fast") ||
            normalized.contains("авто") ||
            normalized.contains("лучш") ||
            normalized.contains("быстр")
    }

    internal suspend fun ensureGlobalSelectionSafe() = TunnelModeApplier.ensureGlobalSelectionSafe()

    internal suspend fun ensureGlobalSelectionSafeWithRetry(
        attempts: Int = 10,
        delayMs: Long = 180L,
    ) = TunnelModeApplier.ensureGlobalSelectionSafeWithRetry(activity, attempts, delayMs)

    /**
     * Run a per-proxy health check on [group] and stream each proxy's delay
     * into the active card as soon as URLTest resolves. Suspends until every
     * proxy has reported (or the call early-outed because the group is
     * missing / wrong type).
     *
     * UI patches are dispatched on the activity's MainScope and target the
     * design property — if the activity has already torn down the design by
     * the time a result lands, the patch is silently dropped. Callers that
     * need `now` / `alive` state should still issue a closing
     * refreshRuntimeGroupDetails — per-proxy push only carries the delay
     * measurement itself.
     */
    private suspend fun runPerProxyHealthCheck(group: String, testUrl: String = "") {
        runCatching {
            withClash {
                healthCheckPerProxy(
                    group,
                    testUrl,
                    object : IProxyDelayObserver {
                        override fun onDelay(
                            grp: String,
                            proxy: String,
                            delayMs: Int,
                            errMsg: String,
                        ) {
                            // Failed URLTest carries errMsg + delayMs == 0. Showing 0 would
                            // render as "0ms" — engine convention is Int.MAX_VALUE for
                            // unreachable, so coerce before the patch.
                            val effective = if (errMsg.isNotEmpty()) Int.MAX_VALUE else delayMs
                            activity.launch {
                                activity.mainDesign?.patchSingleProxyDelay(grp, proxy, effective)
                            }
                        }

                        override fun onComplete(error: String?) {
                            // No-op: the outer suspend returns via await() in
                            // ClashManager.healthCheckPerProxy.
                        }
                    },
                )
            }
        }
    }

    /**
     * TV v5: handshake-only delay test for a whole group (Mythaia HANDSHAKE
     * method). Dials each proxy to HANDSHAKE_TARGET and stops the moment the
     * connection is established — NO HTTP request. Results stream into the
     * handshake map as dials resolve; a failed dial patches Int.MAX_VALUE
     * (honest timeout, renders "—"). This REPLACES the engine url-test for
     * DISPLAY: the url-test's full HTTP HEAD fails for most nodes on this
     * subscription (v4 TV: 2/20 measured, 518/542ms) while the handshake
     * measures every reachable node at ~40-70ms. The core's own automatic
     * url-test timer (which drives auto-select) is untouched — this is
     * display only. The custom testUrl HTTP target does not apply to a
     * handshake probe, which measures the connection, not a page fetch.
     */
    private suspend fun runHandshakeDelayCheck(group: String, profileUuid: UUID) {
        runCatching {
            withClash {
                handshakeDelay(
                    group,
                    HANDSHAKE_TARGET,
                    HANDSHAKE_TIMEOUT_MS,
                    object : IProxyDelayObserver {
                        override fun onDelay(
                            grp: String,
                            proxy: String,
                            delayMs: Int,
                            errMsg: String,
                        ) {
                            // Failed handshake carries errMsg + delayMs == 0. Showing 0 would
                            // render as "0ms" — engine convention is Int.MAX_VALUE for
                            // unreachable, so coerce before the patch.
                            val effective = if (errMsg.isNotEmpty()) Int.MAX_VALUE else delayMs
                            activity.launch {
                                activity.mainDesign?.patchHandshakeDelayResults(
                                    profileUuid,
                                    mapOf(proxy to effective),
                                )
                            }
                        }

                        override fun onComplete(error: String?) {
                            // No-op: the outer suspend returns via await() in
                            // ClashManager.handshakeDelay.
                        }
                    },
                )
            }
        }
    }

    /**
     * Single-node twin of [runHandshakeDelayCheck]: one handshake dial for
     * [proxy] inside [group], result pushed through the same handshake map.
     * A failed lookup (proxy not found) clears the capsule's pending state
     * instead of leaving "…" behind.
     */
    private suspend fun runSingleHandshakeDelayCheck(group: String, proxy: String, profileUuid: UUID) {
        val ok = runCatching {
            withClash {
                handshakeDelayProxy(
                    group,
                    proxy,
                    HANDSHAKE_TARGET,
                    HANDSHAKE_TIMEOUT_MS,
                    object : IProxyDelayObserver {
                        override fun onDelay(
                            grp: String,
                            proxyName: String,
                            delayMs: Int,
                            errMsg: String,
                        ) {
                            val effective = if (errMsg.isNotEmpty()) Int.MAX_VALUE else delayMs
                            Log.d("handshake ping: $grp / $proxyName -> ${delayMs}ms err='$errMsg'")
                            activity.launch {
                                activity.mainDesign?.patchHandshakeDelayResults(
                                    profileUuid,
                                    mapOf(proxyName to effective),
                                )
                            }
                        }

                        override fun onComplete(error: String?) {
                            // The outer suspend returns via await() in ClashManager.handshakeDelayProxy.
                            if (error != null) Log.w("handshake ping: $group / $proxy failed: $error")
                        }
                    },
                )
            }
        }.onFailure { e -> Log.w("handshake ping: $group / $proxy threw", e) }.isSuccess
        if (!ok) design?.clearNodePingPending(proxy)
    }

    /** Groups already warmed up this session, so a group is url-tested at most once (O-07). */
    internal val warmedGroups = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /**
     * Warm up (url-test) a single group and its nested auto subtree — once per session. This is the
     * lazy replacement for the old blanket connect-time warmup that url-tested EVERY auto group;
     * on a heavy subscription (200-node url-test groups) that saturated the engine on connect, which
     * showed up as an "infinite ping" and made proxy switching sluggish (O-07). We now test only the
     * group the user actually looks at (see [MainActivity]'s visibleGroupChanged handler); the
     * subtree walk still covers kaso.fyi-style layouts where the visible root is a plain select over
     * a `hidden: true` url-test subtree.
     */
    internal suspend fun warmUpGroupSubtree(rootGroup: String): Set<String> = coroutineScope {
        if (rootGroup.isBlank() || !warmedGroups.add(rootGroup)) return@coroutineScope emptySet()
        waitForProxyEngineReady()

        val subtree = collectRuntimeGroupTree(rootGroup).ifEmpty { setOf(rootGroup) }
        val autoGroups = linkedSetOf<String>()
        for (groupName in subtree) {
            val group = runCatching {
                withClash { queryProxyGroup(groupName, com.github.kr328.clash.core.model.ProxySort.Default) }
            }.getOrNull() ?: continue
            if (isAutoProxyGroup(groupName, group)) {
                autoGroups += groupName
            }
        }
        if (autoGroups.isEmpty()) return@coroutineScope emptySet()

        // Prime engine state so per-proxy push has rows to land on. Without this, the first warmup
        // cycle would have nowhere to write — proxyDetails is empty until the user scrolls in.
        val primed = refreshRuntimeGroupDetails(autoGroups)
        if (primed.isNotEmpty()) {
            design?.patchProxyDetails(primed)
        }

        autoGroups.map { group ->
            launch { runPerProxyHealthCheck(group) }
        }.joinAll()
        autoGroups.toSet()
    }

    internal suspend fun CoroutineScope.pingProfileNodes(
        design: MainDesign,
        profile: Profile,
        group: String,
        nodeNames: List<String>,
        testUrl: String,
        scheduleDashboardRefresh: () -> Unit,
    ) {
        try {
            design.setPingingProfile(profile.uuid)
            design.clearStandalonePingForProfile(profile.uuid)
            design.clearHandshakeDelaysForProfile(profile.uuid)
            val engineReady = runCatching {
                resolveStatusSnapshot().serviceRunning &&
                    withClash { queryProxyGroupNames(false).isNotEmpty() }
            }.getOrDefault(false)
            if (engineReady) {
                val activeUuid = withProfile { queryActive()?.uuid }
                if (activeUuid != profile.uuid && profile.imported) {
                    withProfile { setActive(profile) }
                }
                waitForProxyEngineReady()
                val groupsToRefresh = collectRuntimeGroupTree(group)
                    .ifEmpty { linkedSetOf(group).filter { it.isNotBlank() }.toSet() }
                // Prime live engine state so per-proxy push has rows to land on.
                // healthCheckPerProxy only updates delays for proxies already
                // present in proxyDetails — without an initial query the very
                // first ping cycle would be a silent no-op until the closing
                // refresh below.
                val primed = refreshRuntimeGroupDetails(groupsToRefresh)
                if (primed.isNotEmpty()) {
                    design.patchProxyDetails(primed)
                }
                val jobs = groupsToRefresh.map { groupName ->
                    // TV v5: handshake probe (Mythaia method) replaces the
                    // engine url-test for DISPLAY. The url-test's full HTTP
                    // HEAD fails for most nodes on this subscription (v4 TV:
                    // 2/20, 518/542ms); the handshake dial measures every
                    // reachable node at ~40-70ms. The engine's own automatic
                    // url-test timer (drives auto-select) is untouched. The
                    // custom testUrl HTTP target does not apply to a
                    // handshake probe, which measures the connection, not a
                    // page fetch.
                    launch { runHandshakeDelayCheck(groupName, profile.uuid) }
                }
                // TV v5: the standalone probe (TLS handshake, or a one-byte
                // application probe for non-TLS servers) still runs alongside
                // the handshake probe as a fallback. A bare TCP connect is
                // answered locally by the VPN tunnel when it is ON (fake
                // 7-10ms, and it masks dead nodes); the handshake requires
                // the server to answer, so the number is real with the VPN
                // on or off and dead nodes honestly time out.
                val tcpTargets = linkedSetOf<String>()
                tcpTargets += nodeNames
                for (detail in primed.values) {
                    for (proxy in detail.proxies) {
                        if (!proxy.type.group) tcpTargets += proxy.name
                    }
                }
                val tcpJobs = tcpTargets.map { name ->
                    launch(Dispatchers.IO) {
                        if (StandalonePing.isBuiltinProxyName(name)) return@launch
                        val yaml = withProfile { readProxyEntryYaml(profile.uuid, name) }
                            ?: return@launch
                        val hp = StandalonePing.parseServerPortFromProxyYaml(yaml) ?: return@launch
                        val sni = StandalonePing.parseServerNameFromProxyYaml(yaml)
                        val ms = StandalonePing.measureHandshakeMs(hp.first, hp.second, sni)
                            .getOrNull()?.toInt() ?: return@launch
                        design.patchStandalonePingResults(profile.uuid, mapOf(name to ms))
                    }
                }
                jobs.forEach { it.join() }
                tcpJobs.forEach { it.join() }
                // Closing refresh captures `now` / `alive` fields the per-proxy
                // push doesn't carry, plus any auto-group selection that the
                // engine's url-test logic flipped after the ping cycle.
                val refreshed = refreshRuntimeGroupDetails(groupsToRefresh)
                if (refreshed.isNotEmpty()) {
                    design.patchProxyDetails(refreshed)
                }
                scheduleDashboardRefresh()
            } else {
                val offlineGroups = withProfile { readProxyGroupsPreview(profile.uuid) }
                val pingTargets = collectOfflineLeafProxyNames(group, nodeNames, offlineGroups)
                val jobs = pingTargets.map { name -> launch(Dispatchers.IO) {
                    if (StandalonePing.isBuiltinProxyName(name)) return@launch
                    val yaml = withProfile { readProxyEntryYaml(profile.uuid, name) }
                        ?: return@launch
                    val hp = StandalonePing.parseServerPortFromProxyYaml(yaml) ?: return@launch
                    val sni = StandalonePing.parseServerNameFromProxyYaml(yaml)
                    val ms = StandalonePing.measureHandshakeMs(hp.first, hp.second, sni)
                        .getOrNull()?.toInt() ?: return@launch
                    design.patchStandalonePingResults(profile.uuid, mapOf(name to ms))
                } }
                jobs.forEach { it.join() }
            }
        } catch (e: Exception) {
            design.showExceptionToast(e)
        } finally {
            design.setPingingProfile(null)
        }
    }

    internal suspend fun pingSingleNode(design: MainDesign, profile: Profile, group: String, proxy: String) {
        try {
            val engineReady = runCatching {
                resolveStatusSnapshot().serviceRunning &&
                    withClash { queryProxyGroupNames(false).isNotEmpty() }
            }.getOrDefault(false)
            val activeUuid = withProfile { queryActive()?.uuid }
            Log.d("single ping: request $group / $proxy engineReady=$engineReady active=$activeUuid profile=${profile.uuid}")
            if (engineReady && activeUuid == profile.uuid) {
                // TV v5: handshake probe (see pingProfileNodes) so the row
                // shows a real handshake latency, not a tunnel-faked TCP
                // number or a full-HTTP-GET number.
                coroutineScope {
                    launch { runSingleHandshakeDelayCheck(group, proxy, profile.uuid) }
                    launch(Dispatchers.IO) {
                        if (StandalonePing.isBuiltinProxyName(proxy)) return@launch
                        val ms = withProfile { readProxyEntryYaml(profile.uuid, proxy) }
                            ?.let { yaml ->
                                StandalonePing.parseServerPortFromProxyYaml(yaml)?.let { hp ->
                                    val sni = StandalonePing.parseServerNameFromProxyYaml(yaml)
                                    StandalonePing.measureHandshakeMs(hp.first, hp.second, sni)
                                        .getOrNull()?.toInt()
                                }
                            }
                        if (ms != null) {
                            design.patchStandalonePingResults(profile.uuid, mapOf(proxy to ms))
                        }
                    }
                }
            } else {
                // Engine not running for this profile: same full-handshake probe
                // the offline ping-all uses, narrowed to the tapped node.
                val ms = if (StandalonePing.isBuiltinProxyName(proxy)) {
                    null
                } else {
                    withProfile { readProxyEntryYaml(profile.uuid, proxy) }
                        ?.let { yaml ->
                            StandalonePing.parseServerPortFromProxyYaml(yaml)?.let { hp ->
                                withContext(Dispatchers.IO) {
                                    val sni = StandalonePing.parseServerNameFromProxyYaml(yaml)
                                    StandalonePing.measureHandshakeMs(hp.first, hp.second, sni)
                                        .getOrNull()?.toInt()
                                }
                            }
                        }
                }
                if (ms != null) {
                    design.patchStandalonePingResults(profile.uuid, mapOf(proxy to ms))
                } else {
                    design.clearNodePingPending(proxy)
                }
            }
        } catch (e: Exception) {
            design.clearNodePingPending(proxy)
            design.showExceptionToast(e)
        }
    }

    /** Proxy-provider YAML keys (sub1, sub2, …) are not leaf proxy names; never persist as selection. */
    internal fun isProxyProviderKeyName(name: String): Boolean =
        name.matches(Regex("^sub\\d+$", RegexOption.IGNORE_CASE))

    internal suspend fun collectRuntimeGroupTree(rootGroup: String): Set<String> {
        if (rootGroup.isBlank()) return emptySet()
        // Include hidden groups too — manual ping for a subscription whose
        // entire url-test/fallback subtree is hidden (visible root is select)
        // would otherwise stop at the root and miss every auto child.
        val knownGroups = runCatching { withClash { queryAllProxyGroupNamesIncludingHidden().toSet() } }
            .getOrDefault(emptySet())
        val seen = linkedSetOf<String>()

        suspend fun visit(groupName: String) {
            if (groupName.isBlank() || groupName in seen) return
            val group = runCatching {
                withClash { queryProxyGroup(groupName, uiStore.proxySort) }
            }.getOrNull() ?: return
            seen += groupName
            for (proxy in group.proxies) {
                if (proxy.type.group || proxy.name in knownGroups) {
                    visit(proxy.name)
                }
            }
        }

        visit(rootGroup)
        return seen
    }

    internal suspend fun refreshRuntimeGroupDetails(groups: Set<String>): Map<String, ProxyGroup> {
        if (groups.isEmpty()) return emptyMap()
        val refreshed = LinkedHashMap<String, ProxyGroup>()
        for (group in groups) {
            val detail = runCatching {
                withClash { queryProxyGroup(group, uiStore.proxySort) }
            }.getOrNull() ?: continue
            refreshed[group] = detail
        }
        return refreshed
    }

    private fun collectOfflineLeafProxyNames(
        rootGroup: String,
        directNames: List<String>,
        groups: Map<String, ProxyGroupPreviewRow>,
    ): List<String> {
        val leaves = linkedSetOf<String>()
        val seenGroups = linkedSetOf<String>()

        fun visitName(name: String) {
            if (name.isBlank()) return
            val nested = groups[name]?.members
            if (nested == null) {
                leaves += name
                return
            }
            if (!seenGroups.add(name)) return
            nested.forEach(::visitName)
        }

        if (rootGroup.isNotBlank() && rootGroup in groups) {
            visitName(rootGroup)
        } else {
            directNames.forEach(::visitName)
        }
        return leaves.toList()
    }
}
