package tv.bbll.revive.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.descendants
import androidx.core.view.doOnPreDraw
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.cast.CastManager
import tv.bbll.revive.data.account.AccountManager
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.ui.dialog.FollowersDialog
import tv.bbll.revive.ui.dialog.UserProfileDialog
import tv.bbll.revive.ui.fragment.AllSeriesFragment
import tv.bbll.revive.ui.fragment.CategoryFragment
import tv.bbll.revive.ui.fragment.DynamicFragment
import tv.bbll.revive.ui.fragment.HomeFragment
import tv.bbll.revive.ui.fragment.LiveFragment
import tv.bbll.revive.ui.fragment.MeFragment
import tv.bbll.revive.ui.fragment.SearchFragment
import tv.bbll.revive.ui.fragment.SettingsFragment
import tv.bbll.revive.ui.fragment.SignInFragment
import tv.bbll.revive.ui.fragment.VideoDetailFragment
import tv.bbll.revive.ui.player.VideoPlayerFragment
import tv.bbll.revive.ui.view.GridFocusRecyclerView
import tv.bbll.revive.ui.view.TabBarView
import tv.bbll.revive.util.AppLog
import tv.bbll.revive.util.UiDebugTracer
import java.lang.ref.WeakReference

class MainActivity : AppCompatActivity() {

    internal val library: tv.bbll.revive.data.WatchLibrary by inject()
    private val networkManager: NetworkManager by inject()
    private val biliExtApi: BiliExtApi by inject()
    private val appState: AppState by inject()
    private val appPrefs: AppPreferences by inject()
    private val castManager: CastManager by inject()
    private val accountManager: AccountManager by inject()

    private lateinit var tabBarView: TabBarView
    private lateinit var divideView: View
    private lateinit var mainBackgroundImage: View
    private lateinit var rootLayout: View
    private lateinit var accountSessionController: MainAccountSessionController
    private lateinit var mainCastBridge: MainCastBridge

    private var lastBackPressMs = 0L
    private var pendingTabAfterLogin: TabBarView.Tab? = null
    private var activeTab: TabBarView.Tab? = null

    private var appliedTheme: String = ""
    private var lastFocusedBeforeOverlay: WeakReference<View>? = null

    override fun attachBaseContext(newBase: Context) {
        val metrics = newBase.resources.displayMetrics
        // Launchers on 4K TVs often render apps at 720p/1080p. Size by the app surface.
        val width = maxOf(metrics.widthPixels, metrics.heightPixels)
        val height = minOf(metrics.widthPixels, metrics.heightPixels)
        val density = (minOf(width / 960f, height / 540f) * 160f).toInt().coerceIn(120, 640)
        val override = Configuration().apply { densityDpi = density }
        super.attachBaseContext(newBase.createConfigurationContext(override))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        appliedTheme = appPrefs.appTheme
        setTheme(
            when (appliedTheme) {
                "黑色" -> R.style.Theme_Blbl_Dark
                "灰色" -> R.style.Theme_Blbl_Gray
                "粉红" -> R.style.Theme_Blbl_Pink
                else -> R.style.Theme_Blbl_NoActionBar
            }
        )
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tabBarView = findViewById(R.id.myTabView)
        divideView = findViewById(R.id.divide)
        mainBackgroundImage = findViewById(R.id.mainBackgroundImage)
        rootLayout = mainBackgroundImage.parent as View
        applyTheme()
        applyFullScreenMode()

        accountSessionController = MainAccountSessionController(
            context = this,
            networkManager = networkManager,
            appState = appState,
            accountManager = accountManager,
            isHostAlive = { !isFinishing && !isDestroyed },
            onAvatarChanged = { avatar -> tabBarView.updateAvatar(avatar) },
            onOpenSignIn = { openSignIn() },
            onAccountSwitched = {
                library.invalidateSession()
                if (!supportFragmentManager.isStateSaved && supportFragmentManager.backStackEntryCount > 0) {
                    supportFragmentManager.popBackStack(null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
                }
                val targetTab = activeTab ?: TabBarView.Tab.HOME
                // Recreate the entire pager on a user change, including offscreen feeds.
                activeTab = null
                tabBarView.selectTab(targetTab)
                handleTabSelection(targetTab)
            },
            onSignedOutComplete = {
                library.invalidateSession()
                activeTab = TabBarView.Tab.HOME
                tabBarView.selectTab(TabBarView.Tab.HOME)
                showMainFragment(HomeFragment())
            }
        )

        mainCastBridge = MainCastBridge(
            canNavigate = {
                !isFinishing && !isDestroyed && !supportFragmentManager.isStateSaved &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            },
            notifyPlay = { Toast.makeText(this, "收到投屏: $it", Toast.LENGTH_SHORT).show() },
            currentPlayerFragment = { currentPlayerFragment() },
            popPlayerImmediate = { supportFragmentManager.popBackStackImmediate() },
            popPlayer = { supportFragmentManager.popBackStack() },
            postDelayed = { delayMs, block -> window.decorView.postDelayed(block, delayMs) },
            openLivePlayer = { roomId, title -> openLivePlayer(roomId, title) },
            openPgcPlayer = { epId, seasonId, cid, aid, title, resumeSec ->
                openPgcPlayer(
                    epId = epId,
                    seasonId = seasonId,
                    cid = cid,
                    aid = aid,
                    title = title,
                    resumeSec = resumeSec
                )
            },
            openVideoPlayer = { bvid, aid, cid, title, resumeSec ->
                openVideoPlayer(
                    bvid = bvid,
                    aid = aid,
                    cid = cid,
                    title = title,
                    upName = "",
                    resumeSec = resumeSec,
                    bypassDetail = true
                )
            }
        )

        tabBarView.updateAvatar(appState.avatar)
        tabBarView.onTabSelected = { tab -> handleTabSelection(tab) }
        tabBarView.onTabPreview = { tab ->
            // Passing an account entry must never launch a dialog or cancel a QR attempt.
            if (canEnterTab() && tab != activeTab && !accountSessionController.hasPendingRestoreAccount() &&
                (appState.isLogin || (tab != TabBarView.Tab.DYNAMIC && tab != TabBarView.Tab.ME)) &&
                supportFragmentManager.findFragmentById(R.id.container) !is SignInFragment
            ) {
                tabBarView.selectTab(tab)
                handleTabSelection(tab)
            }
        }
        if (savedInstanceState != null) {
            activeTab = savedInstanceState.getString("active_tab")?.let(TabBarView.Tab::valueOf)
            pendingTabAfterLogin = savedInstanceState.getString("login_tab")?.let(TabBarView.Tab::valueOf)
            activeTab?.let(tabBarView::selectTab)
        }
        UiDebugTracer.attachFocusTracer("Main", window.decorView)

        supportFragmentManager.addOnBackStackChangedListener {
            val inPlayer = currentPlayerFragment() != null
            rootLayout.visibility = if (inPlayer) View.GONE else View.VISIBLE
            if (!inPlayer && supportFragmentManager.backStackEntryCount == 0) {
                val target = lastFocusedBeforeOverlay?.get()
                lastFocusedBeforeOverlay = null
                if (target != null && target.isAttachedToWindow && target.isFocusable) {
                    rootLayout.post {
                        if (supportFragmentManager.backStackEntryCount == 0 && target.isAttachedToWindow && target.isShown) {
                            target.requestFocus()
                        }
                    }
                }
            }
        }

        if (savedInstanceState == null) {
            openConfiguredStartPage()
            tabBarView.focusTab(activeTab ?: TabBarView.Tab.HOME)
        }

        lifecycleScope.launch(Dispatchers.IO) {
            appPrefs.enforceCacheLimit(cacheDir)
        }
        library.changes.observe(this) {
            (rootLayout as android.view.ViewGroup).descendants.filterIsInstance<androidx.recyclerview.widget.RecyclerView>().forEach {
                (it.adapter as? tv.bbll.revive.ui.adapter.VideoGridAdapter)?.refreshProgress(it)
            }
        }
        accountSessionController.initSession()
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { watchLiveAlerts() }
        }
        castManager.attachBridge(mainCastBridge)
        castManager.startIfEnabled()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBackNavigation()
            }
        })
    }

    private suspend fun watchLiveAlerts() {
        var owner = 0L
        var previous: Set<Long>? = null
        while (true) {
            if (!library.reminders) {
                previous = null
                kotlinx.coroutines.delay(10_000)
                continue
            }
            if (owner != library.owner) {
                previous = null
                owner = library.owner
            }
            val rooms = linkedMapOf<Long, String>()
            var valid = true
            for (page in 1..3) {
                val result = biliExtApi.followingLive(page)
                if (result.needsLogin || result.error != null || owner != library.owner || !library.reminders) {
                    valid = false
                    break
                }
                val more = result.hasMoreLiveRooms(rooms.keys)
                result.rooms.forEach { rooms[it.roomid] = it.uname.orEmpty().ifBlank { it.title.orEmpty() } }
                if (!more) break
            }
            if (valid) {
                val added = rooms.keys - (previous ?: rooms.keys)
                if (added.isNotEmpty()) android.widget.Toast.makeText(this,
                    added.take(3).joinToString("、") { rooms[it].orEmpty() } + " 开播了", android.widget.Toast.LENGTH_LONG).show()
                previous = rooms.keys.toSet()
            }
            kotlinx.coroutines.delay(120_000)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("active_tab", activeTab?.name)
        outState.putString("login_tab", pendingTabAfterLogin?.name)
        super.onSaveInstanceState(outState)
    }

    override fun onResumeFragments() {
        super.onResumeFragments()
        mainCastBridge.onHostResumed()
        if (supportFragmentManager.findFragmentByTag(TAG_PLAYER) == null) library.sync(networkManager) {}
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::mainCastBridge.isInitialized) {
            castManager.detachBridge(mainCastBridge)
        }
        castManager.stop()
    }

    fun applyTheme() {
        val current = appPrefs.appTheme
        if (current != appliedTheme) {
            recreate()
            return
        }
        when (current) {
            "黑色" -> {
                mainBackgroundImage.visibility = View.GONE
                rootLayout.setBackgroundColor(android.graphics.Color.BLACK)
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
            }
            "灰色" -> {
                val gray = android.graphics.Color.parseColor(tv.bbll.revive.util.ThemePalette.GRAY_BG_HEX)
                mainBackgroundImage.visibility = View.GONE
                rootLayout.setBackgroundColor(gray)
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(gray))
            }
            else -> {
                mainBackgroundImage.setBackgroundResource(if (current == "粉红") R.mipmap.background_image else R.drawable.tv_night)
                mainBackgroundImage.visibility = View.VISIBLE
                rootLayout.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            }
        }
    }

    fun applyFullScreenMode() {
        val enabled = appPrefs.fullScreenMode
        WindowCompat.setDecorFitsSystemWindows(window, !enabled)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (enabled) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun openConfiguredStartPage() {
        val hasCachedUser = appState.userMid > 0L
        when (appPrefs.startPage) {
            "热门" -> {
                activeTab = TabBarView.Tab.HOME
                tabBarView.selectTab(TabBarView.Tab.HOME)
                showMainFragment(HomeFragment.newInstance(1))
            }
            "番剧" -> {
                activeTab = TabBarView.Tab.HOME
                tabBarView.selectTab(TabBarView.Tab.HOME)
                showMainFragment(HomeFragment.newInstance(2))
            }
            "影视" -> {
                activeTab = TabBarView.Tab.HOME
                tabBarView.selectTab(TabBarView.Tab.HOME)
                showMainFragment(HomeFragment.newInstance(3))
            }
            "分区" -> {
                activeTab = TabBarView.Tab.CATEGORY
                tabBarView.selectTab(TabBarView.Tab.CATEGORY)
                showMainFragment(CategoryFragment())
            }
            "直播" -> {
                activeTab = TabBarView.Tab.LIVE
                tabBarView.selectTab(TabBarView.Tab.LIVE)
                showMainFragment(LiveFragment())
            }
            "动态" -> {
                activeTab = TabBarView.Tab.DYNAMIC
                tabBarView.selectTab(TabBarView.Tab.DYNAMIC)
                if (hasCachedUser) {
                    showMainFragment(DynamicFragment())
                } else {
                    pendingTabAfterLogin = TabBarView.Tab.DYNAMIC
                    showMainFragment(SignInFragment())
                }
            }
            "历史" -> {
                activeTab = TabBarView.Tab.ME
                tabBarView.selectTab(TabBarView.Tab.ME)
                if (hasCachedUser) {
                    showMainFragment(MeFragment.newInstance(0))
                } else {
                    pendingTabAfterLogin = TabBarView.Tab.ME
                    showMainFragment(SignInFragment())
                }
            }
            "稍后观看" -> {
                activeTab = TabBarView.Tab.ME
                tabBarView.selectTab(TabBarView.Tab.ME)
                if (hasCachedUser) {
                    showMainFragment(MeFragment.newInstance(4))
                } else {
                    pendingTabAfterLogin = TabBarView.Tab.ME
                    showMainFragment(SignInFragment())
                }
            }
            else -> {
                activeTab = TabBarView.Tab.HOME
                tabBarView.selectTab(TabBarView.Tab.HOME)
                showMainFragment(HomeFragment.newInstance(0))
            }
        }
    }

    private fun handleTabSelection(tab: TabBarView.Tab) {
        if (tab != TabBarView.Tab.AVATAR && accountSessionController.hasPendingRestoreAccount()) {
            accountSessionController.restorePendingAccount(silent = false)
        }
        if (tab == activeTab && tab != TabBarView.Tab.AVATAR && tab != TabBarView.Tab.SETTING && tab != TabBarView.Tab.SEARCH) {
            val current = supportFragmentManager.findFragmentById(R.id.container)
            if (current is tv.bbll.revive.ui.view.Refreshable) {
                current.refreshCurrentPage()
                return
            }
        }
        if (tab != TabBarView.Tab.AVATAR) {
            activeTab = tab
        }
        AppLog.i("Nav", "tab=${tab.name}")
        when (tab) {
            TabBarView.Tab.SEARCH -> showMainFragment(SearchFragment())
            TabBarView.Tab.HOME -> showMainFragment(HomeFragment())
            TabBarView.Tab.CATEGORY -> showMainFragment(CategoryFragment())
            TabBarView.Tab.DYNAMIC -> {
                if (appState.isLogin) {
                    showMainFragment(DynamicFragment())
                } else {
                    pendingTabAfterLogin = TabBarView.Tab.DYNAMIC
                    showMainFragment(SignInFragment())
                }
            }
            TabBarView.Tab.LIVE -> showMainFragment(LiveFragment())
            TabBarView.Tab.ME -> {
                if (appState.isLogin) {
                    showMainFragment(MeFragment())
                } else {
                    pendingTabAfterLogin = TabBarView.Tab.ME
                    showMainFragment(SignInFragment())
                }
            }
            TabBarView.Tab.AVATAR -> {
                if (appState.isLogin) {
                    showUserInfoDialog()
                } else if (accountSessionController.hasSavedAccounts()) {
                    accountSessionController.showAccountSwitchDialog()
                } else {
                    pendingTabAfterLogin = TabBarView.Tab.HOME
                    showMainFragment(SignInFragment())
                }
            }
            TabBarView.Tab.SETTING -> showMainFragment(SettingsFragment())
        }
    }

    private fun showUserInfoDialog() {
        val currentMid = appState.userMid
        UserProfileDialog(
            context = this,
            networkManager = networkManager,
            biliExtApi = biliExtApi,
            appState = appState,
            targetMid = currentMid,
            initialName = appState.nickname,
            initialFace = appState.avatar,
            isSelf = true,
            onSelectVideo = { item ->
                openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName)
            },
            onOpenFollowing = { openFollowingUpList() },
            onOpenFollowers = { showFollowersDialog() },
            onSwitchAccount = { accountSessionController.showAccountSwitchDialog() },
            onSignedOut = { accountSessionController.handleSignedOut(currentMid) }
        ).show()
    }

    fun showUpProfileDialog(
        mid: Long,
        name: String,
        face: String = "",
        defaultToDynamics: Boolean = false,
        onFollowChanged: ((Boolean) -> Unit)? = null
    ) {
        if (mid <= 0L) return
        UserProfileDialog(
            context = this,
            networkManager = networkManager,
            biliExtApi = biliExtApi,
            appState = appState,
            targetMid = mid,
            initialName = name,
            initialFace = face,
            isSelf = false,
            onSelectVideo = { item ->
                openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName)
            },
            onFollowChanged = onFollowChanged,
            defaultToDynamics = defaultToDynamics
        ).show()
    }

    private fun openFollowingUpList() {
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack(
                null,
                androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE
            )
        }
        activeTab = TabBarView.Tab.DYNAMIC
        tabBarView.selectTab(TabBarView.Tab.DYNAMIC)
        val current = supportFragmentManager.findFragmentById(R.id.container)
        if (current is DynamicFragment) {
            current.focusFollowingList()
        } else {
            showMainFragment(DynamicFragment.newInstance(focusFollowingList = true))
        }
    }

    private fun showFollowersDialog() {
        if (!appState.isLogin || appState.userMid <= 0L) {
            Toast.makeText(this, "请先登录", Toast.LENGTH_SHORT).show()
            return
        }
        FollowersDialog(
            context = this,
            biliExtApi = biliExtApi,
            userMid = appState.userMid,
            onSelectFollower = { entry ->
                showUpProfileDialog(entry.mid, entry.uname, entry.face)
            }
        ).show()
    }

    fun onLoginSuccess() {
        accountSessionController.clearPendingRestoreAccount()
        Toast.makeText(this, "登录成功", Toast.LENGTH_SHORT).show()
        accountSessionController.refreshUserProfile {
            val target = pendingTabAfterLogin ?: TabBarView.Tab.HOME
            pendingTabAfterLogin = null
            tabBarView.selectTab(target)
            handleTabSelection(target)
        }
    }

    fun refreshUserProfile(onDone: (() -> Unit)? = null) {
        accountSessionController.refreshUserProfile(onDone)
    }

    private fun showMainFragment(fragment: Fragment) {
        if (isFinishing || isDestroyed) return
        val tx = supportFragmentManager.beginTransaction()
            .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out)
            .replace(R.id.container, fragment)
        if (supportFragmentManager.isStateSaved) {
            tx.commitAllowingStateLoss()
        } else {
            tx.commit()
        }
    }

    fun openUserInfoOrSignIn() {
        if (appState.isLogin) {
            showUserInfoDialog()
        } else if (accountSessionController.hasSavedAccounts()) {
            accountSessionController.showAccountSwitchDialog()
        } else {
            openSignIn()
        }
    }

    fun openSignIn(returnToLive: Boolean = false) {
        pendingTabAfterLogin = if (returnToLive) TabBarView.Tab.LIVE else TabBarView.Tab.HOME
        tabBarView.selectTab(if (returnToLive) TabBarView.Tab.LIVE else TabBarView.Tab.AVATAR)
        val signIn = SignInFragment()
        if (returnToLive) tabBarView.focusTab(TabBarView.Tab.LIVE)
        showMainFragment(signIn)
        if (returnToLive) rootLayout.post {
            if (canEnterTab() && tabBarView.focusedTab == TabBarView.Tab.LIVE &&
                supportFragmentManager.findFragmentById(R.id.container) === signIn
            ) {
                signIn.view?.findViewById<View>(R.id.button_check_result)?.requestFocus()
            }
        }
    }

    fun openUpSpace(mid: String, name: String, face: String = "") {
        val midLong = mid.toLongOrNull() ?: 0L
        if (midLong <= 0L) return
        val isSelfProfile = appState.isLogin && appState.userMid == midLong
        UserProfileDialog(
            context = this,
            networkManager = networkManager,
            biliExtApi = biliExtApi,
            appState = appState,
            targetMid = midLong,
            initialName = name,
            initialFace = face,
            isSelf = isSelfProfile,
            onSelectVideo = { item ->
                if (item.isLive) {
                    openLivePlayer(item.roomId, item.title, item.upName, item.upMid)
                } else {
                    openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName, bypassDetail = true, preferLatestPart = true)
                }
            },
            onOpenFollowing = if (isSelfProfile) {
                { openFollowingUpList() }
            } else null,
            onOpenFollowers = if (isSelfProfile) {
                { showFollowersDialog() }
            } else null,
            onSwitchAccount = if (isSelfProfile) {
                { accountSessionController.showAccountSwitchDialog() }
            } else null,
            onSignedOut = if (isSelfProfile) {
                { accountSessionController.handleSignedOut(midLong) }
            } else null
        ).show()
    }

    fun openSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack(
                null,
                androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE
            )
        }
        activeTab = TabBarView.Tab.SEARCH
        tabBarView.selectTab(TabBarView.Tab.SEARCH)
        showMainFragment(SearchFragment.newInstance(trimmed))
    }

    private fun saveFocusBeforeOverlay() {
        if (supportFragmentManager.backStackEntryCount == 0) {
            val focused = currentFocus
            if (focused != null && focused.isAttachedToWindow) {
                lastFocusedBeforeOverlay = WeakReference(focused)
            }
        }
    }

    fun openVideoPlayer(
        bvid: String,
        aid: Long = 0L,
        cid: Long = 0L,
        title: String = "",
        upName: String = "",
        resumeSec: Long = 0L,
        bypassDetail: Boolean = false,
        laterQueue: List<tv.bbll.revive.ui.adapter.MediaCardItem>? = null,
        preferLatestPart: Boolean = !bypassDetail
    ) {
        saveFocusBeforeOverlay()
        val previous = if (resumeSec == 0L) library.find(aid, bvid, cid = if (preferLatestPart) 0 else cid) else null
        val selectedCid = previous?.cid?.takeIf { it > 0L } ?: cid
        if (!bypassDetail && appPrefs.showVideoDetail && (bvid.isNotEmpty() || aid > 0L)) {
            openVideoDetail(bvid, aid, selectedCid, title, upName, previous?.resume ?: resumeSec)
            return
        }
        val player = VideoPlayerFragment.forVideo(bvid, aid, selectedCid,
            title, upName, previous?.resume ?: resumeSec)
        player.laterQueue = laterQueue
        AppLog.i("Nav", "openPlayer mode=VOD bypassDetail=$bypassDetail")
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, player, TAG_PLAYER)
            .addToBackStack(TAG_PLAYER)
            .commit()
    }

    fun openVideoDetail(
        bvid: String,
        aid: Long = 0L,
        cid: Long = 0L,
        title: String = "",
        upName: String = "",
        resumeSec: Long = 0L
    ) {
        saveFocusBeforeOverlay()
        val detail = VideoDetailFragment.newInstance(bvid, aid, cid, title, upName, resumeSec)
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, detail, TAG_VIDEO_DETAIL)
            .addToBackStack(TAG_VIDEO_DETAIL)
            .commit()
    }

    fun openPgcPlayer(epId: Long, seasonId: Long = 0L, cid: Long = 0L, aid: Long = 0L, title: String = "", resumeSec: Long = 0L) {
        saveFocusBeforeOverlay()
        val resume = if (resumeSec != 0L) resumeSec else library.find(aid, "", epId)?.resume ?: 0
        val player = VideoPlayerFragment.forPgc(epId, seasonId, cid, aid, title, resume)
        AppLog.i("Nav", "openPlayer mode=PGC")
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, player, TAG_PLAYER)
            .addToBackStack(TAG_PLAYER)
            .commit()
    }

    fun openLivePlayer(roomId: Long, title: String, upName: String = "", upMid: String = "",
                       channels: List<tv.bbll.revive.ui.adapter.MediaCardItem> = emptyList()) {
        saveFocusBeforeOverlay()
        val player = VideoPlayerFragment.forLive(roomId, title, upName, upMid)
        player.channels = channels
        AppLog.i("Nav", "openPlayer mode=LIVE")
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, player, TAG_PLAYER)
            .addToBackStack(TAG_PLAYER)
            .commit()
    }

    fun openAllSeries(seasonType: Int) {
        saveFocusBeforeOverlay()
        val frag = AllSeriesFragment.newInstance(seasonType)
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, frag, TAG_ALL_SERIES)
            .addToBackStack(TAG_ALL_SERIES)
            .commit()
    }

    private fun currentPlayerFragment(): VideoPlayerFragment? =
        supportFragmentManager.findFragmentByTag(TAG_PLAYER) as? VideoPlayerFragment

    private fun canEnterTab() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
        supportFragmentManager.backStackEntryCount == 0 && !supportFragmentManager.isStateSaved

    private fun enterTab(tab: TabBarView.Tab) {
        tabBarView.cancelPreview()
        val current = supportFragmentManager.findFragmentById(R.id.container)
        // HOME can be the destination after an avatar login, but never hosts a login page.
        val switching = tab != activeTab || tab == TabBarView.Tab.AVATAR ||
            (current is SignInFragment && (pendingTabAfterLogin != tab || tab == TabBarView.Tab.HOME))
        tabBarView.selectTab(tab)
        if (switching) {
            handleTabSelection(tab)
        }
        if (tab == TabBarView.Tab.AVATAR) return
        // A preview may already be on screen. Transfer focus before the next D-pad event.
        val preview = current?.view as? ViewGroup
        if (!switching && preview != null && preview.isLaidOut && !preview.isLayoutRequested) {
            focusTabContent(tab, preview)
            return
        }
        // Wait for the fragment transaction and the active ViewPager page to lay out.
        rootLayout.post {
            if (!canEnterTab() || tabBarView.focusedTab != tab) return@post
            val page = supportFragmentManager.findFragmentById(R.id.container)?.view as? ViewGroup
                ?: return@post
            page.doOnPreDraw {
                if (!canEnterTab() || tabBarView.focusedTab != tab || activeTab != tab) return@doOnPreDraw
                if (supportFragmentManager.findFragmentById(R.id.container)?.view === page) focusTabContent(tab, page)
            }
            page.invalidate()
        }
    }

    private fun focusTabContent(tab: TabBarView.Tab, page: ViewGroup) {
        val bounds = Rect()
        val visible = page.descendants.filter { it.isShown && it.getGlobalVisibleRect(bounds) }
        // Settings has its own section column before the list of options.
        if (tab == TabBarView.Tab.SETTING && visible.firstOrNull { it.isFocusable && it.isSelected }?.requestFocus() == true) return
        val grid = visible.filterIsInstance<GridFocusRecyclerView>().firstOrNull()
        if (grid?.paging?.enter() == true || grid?.requestFocus() == true) return
        if (tab == TabBarView.Tab.SEARCH && page.findViewById<View>(R.id.view_keyboard)?.requestFocus() == true) return
        visible.firstOrNull { it.isFocusable && it.isEnabled }?.requestFocus()
    }

    private fun returnToRail() {
        tabBarView.focusTab(activeTab ?: TabBarView.Tab.HOME)
    }

    private fun exitsFirstColumn(): Boolean {
        val focused = currentFocus ?: return false
        if (focused is android.widget.EditText) return false
        var parent: View? = focused
        while (parent != null && parent.id != R.id.container) {
            if (parent is GridFocusRecyclerView) {
                if (parent.id == R.id.recyclerViewRight || parent.id == R.id.recyclerViewSetting || parent.trapLeftEdge) return false
                if (parent.layoutManager !is GridLayoutManager && !parent.enableLinearVerticalNavigation) break
                val columns = (parent.layoutManager as? GridLayoutManager)?.spanCount ?: 1
                val index = parent.findContainingViewHolder(focused)?.bindingAdapterPosition ?: 0
                return index % columns == 0
            }
            parent = parent.parent as? View
        }
        var target = focused.focusSearch(View.FOCUS_LEFT)
        while (target != null) {
            if (target == tabBarView) return true
            target = target.parent as? View
        }
        return false
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        UiDebugTracer.logKeyEvent("Main", event, currentFocus)
        val player = currentPlayerFragment()
        if (player != null && player.handleKeyEvent(event)) {
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && canEnterTab()) {
            val tab = tabBarView.focusedTab
            if (tab != null && event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (event.repeatCount == 0) enterTab(tab)
                return true
            }
            if (tab == null && event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && exitsFirstColumn()) {
                returnToRail()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleBackNavigation() {
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack()
            return
        }
        val current = supportFragmentManager.findFragmentById(R.id.container)
        if (current is SignInFragment && accountSessionController.restorePendingAccount(silent = false)) {
            val targetTab = activeTab ?: TabBarView.Tab.HOME
            tabBarView.selectTab(targetTab)
            handleTabSelection(targetTab)
            return
        }
        if (current is SignInFragment && pendingTabAfterLogin == TabBarView.Tab.LIVE) {
            pendingTabAfterLogin = null
            activeTab = TabBarView.Tab.LIVE
            tabBarView.selectTab(TabBarView.Tab.LIVE)
            showMainFragment(LiveFragment())
            returnToRail()
            return
        }
        if (current !is SignInFragment && !tabBarView.hasFocus()) {
            returnToRail()
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastBackPressMs < 2000L) {
            finish()
        } else {
            lastBackPressMs = now
            Toast.makeText(this, "再按一次返回键退出", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val TAG_PLAYER = "video_player"
        private const val TAG_VIDEO_DETAIL = "video_detail"
        private const val TAG_ALL_SERIES = "all_series"
    }
}
