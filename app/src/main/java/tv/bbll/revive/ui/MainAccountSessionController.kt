package tv.bbll.revive.ui

import android.content.Context
import android.widget.Toast
import tv.bbll.revive.AppState
import tv.bbll.revive.data.account.AccountManager
import tv.bbll.revive.data.account.AccountSessionState
import tv.bbll.revive.model.user.UserDetailInfoModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.GetBiliTicketWrapper
import tv.bbll.revive.ui.dialog.AccountSwitchDialog

/**
 * Coordinates Bilibili login session lifecycle, WBI/BiliTicket bootstrap, and multi-account
 * snapshot/switch/restore state for [MainActivity].
 *
 * Invariant: adding a new account clears ONLY local cookies via [NetworkManager.clearLocalCookies]
 * (never server-side sign-out) and remembers the previous account ID so cancelling sign-in
 * restores the prior session intact.
 */
internal class MainAccountSessionController(
    private val context: Context,
    private val networkManager: NetworkManager,
    private val appState: AppState,
    private val accountManager: AccountManager,
    private val isHostAlive: () -> Boolean,
    private val onAvatarChanged: (String?) -> Unit,
    private val onOpenSignIn: () -> Unit,
    private val onAccountSwitched: () -> Unit,
    private val onSignedOutComplete: () -> Unit
) {
    private val session = AccountSessionState()

    fun hasSavedAccounts(): Boolean = accountManager.listAccounts().isNotEmpty()

    fun hasPendingRestoreAccount(): Boolean = session.pendingMid != null

    fun clearPendingRestoreAccount() {
        session.changed()
    }

    fun initSession() {
        try {
            networkManager.getBiliTicket(object : NetResultCallback<BaseResponse<GetBiliTicketWrapper>> {
                override fun onResponse(response: BaseResponse<GetBiliTicketWrapper>?) {}
                override fun onFailure(th: Throwable?) {}
            })
        } catch (_: Exception) {
        }
        refreshUserProfile()
    }

    fun refreshUserProfile(onDone: (() -> Unit)? = null) {
        val generation = session.generation
        val client = networkManager.httpClient
        fun isCurrent() = isHostAlive() && generation == session.generation && client === networkManager.httpClient
        networkManager.getUserDetailInfo(object : NetResultCallback<BaseResponse<UserDetailInfoModel>> {
            override fun onResponse(response: BaseResponse<UserDetailInfoModel>?) {
                if (!isCurrent()) return
                val previousMid = appState.userMid
                val info = response?.data
                if (info?.wbi_img != null) {
                    networkManager.setWbiInfo(info.wbi_img)
                }
                if (info != null && info.mid > 0L) {
                    val isVip = info.vipStatus == 1
                    val vipLabel = info.vip_label?.text.orEmpty()
                        .ifEmpty { if (isVip) "大会员" else "普通会员" }
                    appState.saveUser(
                        mid = info.mid,
                        nickname = info.uname.orEmpty(),
                        avatar = info.face.orEmpty(),
                        level = info.level_info?.current_level ?: 0,
                        vipLabel = vipLabel,
                        isVip = isVip,
                        coinMoney = info.money
                    )
                    saveCurrentAccountSnapshot()
                } else if (response?.code == -101) {
                    appState.clearUser()
                }
                if (!isCurrent()) return
                onAvatarChanged(appState.avatar)
                if (previousMid > 0L && previousMid != appState.userMid) {
                    session.changed()
                    onAccountSwitched()
                }
                onDone?.invoke()
            }

            override fun onFailure(th: Throwable?) {
                if (!isCurrent()) return
                onAvatarChanged(appState.avatar)
                onDone?.invoke()
            }
        })
    }

    fun saveCurrentAccountSnapshot() {
        if (!appState.isLogin || appState.userMid <= 0L) return
        val cookies = networkManager.exportCookieSnapshot()
        if (cookies.isEmpty()) return
        accountManager.saveAccount(
            AccountManager.SavedAccount(
                mid = appState.userMid,
                nickname = appState.nickname,
                avatar = appState.avatar,
                level = appState.userLevel,
                vipLabel = appState.userVip,
                cookies = cookies
            )
        )
    }

    fun showAccountSwitchDialog() {
        saveCurrentAccountSnapshot()
        AccountSwitchDialog(
            context = context,
            accountManager = accountManager,
            currentMid = if (appState.isLogin) appState.userMid else 0L,
            onSwitchAccount = { target -> switchToAccount(target) },
            onAddAccount = {
                saveCurrentAccountSnapshot()
                session.beginAdding(if (appState.isLogin) appState.userMid else 0L)
                networkManager.clearLocalCookies()
                appState.clearUser()
                onAvatarChanged(null)
                onOpenSignIn()
            },
            onRemoveAccount = { target ->
                session.removed(target.mid)
                accountManager.removeAccount(target.mid)
                Toast.makeText(
                    context,
                    "已移除账号 ${target.nickname.ifEmpty { target.mid.toString() }}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        ).show()
    }

    fun restorePendingAccount(silent: Boolean): Boolean {
        val acc = session.takePending(accountManager.listAccounts()) ?: return false
        applyAccountSnapshot(acc)
        refreshUserProfile()
        if (!silent) {
            Toast.makeText(
                context,
                "已恢复账号 ${acc.nickname.ifEmpty { "UID ${acc.mid}" }}",
                Toast.LENGTH_SHORT
            ).show()
        }
        return true
    }

    fun handleSignedOut(mid: Long) {
        if (!isHostAlive() || !session.beginSignOut(mid, appState.userMid)) return
        accountManager.removeAccount(mid)
        networkManager.signOut()
        appState.clearUser()
        onAvatarChanged(null)
        Toast.makeText(context, "已退出登录", Toast.LENGTH_SHORT).show()
        onSignedOutComplete()
    }

    private fun switchToAccount(target: AccountManager.SavedAccount) {
        saveCurrentAccountSnapshot()
        applyAccountSnapshot(target)
        Toast.makeText(
            context,
            "已切换到 ${target.nickname.ifEmpty { "UID ${target.mid}" }}",
            Toast.LENGTH_SHORT
        ).show()
        // Detach the old account's feeds before the profile lookup can block on the network.
        onAccountSwitched()
        refreshUserProfile()
    }

    private fun applyAccountSnapshot(target: AccountManager.SavedAccount) {
        session.changed()
        networkManager.restoreCookieSnapshot(target.cookies)
        appState.saveUser(
            mid = target.mid,
            nickname = target.nickname,
            avatar = target.avatar,
            level = target.level,
            vipLabel = target.vipLabel,
            isVip = null,
            coinMoney = 0f
        )
        onAvatarChanged(target.avatar)
    }
}
