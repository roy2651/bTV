package tv.bbll.revive.ui.fragment

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.QrLoginSession
import tv.bbll.revive.ui.MainActivity

class SignInFragment : Fragment() {

    private val networkManager: NetworkManager by inject()
    private val appState: AppState by inject()

    private lateinit var qrImage: ImageView
    private lateinit var progressBar: ProgressBar
    private lateinit var statusText: TextView
    private lateinit var checkButton: Button

    private var login: QrLoginSession? = null
    private var requestPending = false
    private var qrcodeKey: String = ""
    private val handler = Handler(Looper.getMainLooper())
    private val pollRunnable = object : Runnable {
        override fun run() {
            if (isAdded && qrcodeKey.isNotEmpty()) {
                checkScanResult()
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_sign_in, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        qrImage = view.findViewById(R.id.imageView)
        progressBar = view.findViewById(R.id.progressBar)
        progressBar.bringToFront()
        qrImage.setBackgroundResource(R.drawable.tv_qr)
        statusText = view.findViewById(R.id.text_result)
        checkButton = view.findViewById(R.id.button_check_result)

        view.findViewById<View>(R.id.button_other_way_login).setOnClickListener {
            if (!requestPending) {
                handler.removeCallbacks(pollRunnable)
                qrcodeKey = ""
                qrImage.setImageDrawable(null)
                loadQrCode()
            }
        }
        checkButton.setOnClickListener {
            if (qrcodeKey.isNotEmpty()) checkScanResult() else loadQrCode()
        }
        loadQrCode()
    }

    private fun loadQrCode() {
        if (requestPending || !isAdded || view == null) return
        requestPending = true
        progressBar.visibility = View.VISIBLE
        statusText.text = "正在获取登录二维码..."
        val attempt = networkManager.beginQrLogin()
        login = attempt
        viewLifecycleOwner.lifecycleScope.launch {
            val data = try {
                attempt.generate()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (!isCurrent(attempt)) return@launch
            requestPending = false
            progressBar.visibility = View.GONE
            if (data == null || data.url.isNullOrEmpty() || data.qrcode_key.isNullOrEmpty()) {
                statusText.text = "获取二维码失败，请重试"
                return@launch
            }
            checkButton.setText(R.string.button_check_scan_result)
            qrcodeKey = data.qrcode_key.orEmpty()
            qrImage.setImageBitmap(createQrBitmap(data.url, 512))
            statusText.text = "请使用哔哩哔哩 App 扫码登录"
            handler.removeCallbacks(pollRunnable)
            handler.postDelayed(pollRunnable, 3000L)
        }
    }

    private fun isCurrent(attempt: QrLoginSession): Boolean =
        login === attempt && isAdded && view != null && parentFragmentManager.findFragmentById(id) === this

    private fun checkScanResult() {
        val attempt = login ?: return
        if (requestPending || !isCurrent(attempt)) return
        handler.removeCallbacks(pollRunnable)
        requestPending = true
        viewLifecycleOwner.lifecycleScope.launch {
            val response = try {
                attempt.poll(qrcodeKey)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (isCurrent(attempt)) {
                    requestPending = false
                    handler.postDelayed(pollRunnable, 4000L)
                }
                return@launch
            }
            if (!isCurrent(attempt)) return@launch
            requestPending = false
            val result = response?.data
            if (response == null || result == null || response.code != 0) {
                statusText.text = "未获取到扫码状态，按确认键重试"
                return@launch
            }
            when (result.code) {
                0 -> {
                    if (!networkManager.completeQrLogin(attempt, response)) {
                        expireQrCode("登录会话已失效，点击刷新")
                        return@launch
                    }
                    requestPending = true
                    statusText.text = "登录成功！"
                    appState.clearUser()
                    handler.removeCallbacks(pollRunnable)
                    (activity as? MainActivity)?.onLoginSuccess()
                }
                86101 -> {
                    statusText.text = "等待扫码..."
                    handler.postDelayed(pollRunnable, 3000L)
                }
                86090 -> {
                    statusText.text = "已扫码，请在手机上确认登录"
                    handler.postDelayed(pollRunnable, 2000L)
                }
                86038 -> expireQrCode("二维码已过期，点击刷新")
                else -> {
                    statusText.text = result.message ?: "状态码: ${result.code}"
                    handler.postDelayed(pollRunnable, 3000L)
                }
            }
        }
    }

    private fun expireQrCode(message: String) {
        statusText.text = message
        qrImage.setImageDrawable(null)
        checkButton.text = "刷新二维码"
        qrcodeKey = ""
        login = null
    }

    private fun createQrBitmap(content: String, size: Int): Bitmap {
        val matrix = MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            val offset = y * size
            for (x in 0 until size) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, size, 0, 0, size, size)
        }
    }

    override fun onDestroyView() {
        // A key-up can reach the outgoing view during the tab fade.
        checkButton.setOnClickListener(null)
        view?.findViewById<View>(R.id.button_other_way_login)?.setOnClickListener(null)
        login = null
        qrcodeKey = ""
        requestPending = false
        handler.removeCallbacksAndMessages(null)
        super.onDestroyView()
    }
}
