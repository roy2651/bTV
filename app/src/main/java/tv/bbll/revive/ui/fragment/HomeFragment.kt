package tv.bbll.revive.ui.fragment

import android.os.Bundle
import android.util.SparseArray
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentStatePagerAdapter
import androidx.viewpager.widget.ViewPager
import com.google.android.material.tabs.TabLayout
import org.koin.android.ext.android.inject
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.R

class HomeFragment : Fragment(), tv.bbll.revive.ui.view.Refreshable {

    private lateinit var viewPager: ViewPager
    private val networkManager: NetworkManager by inject()
    private val savedLauncher by lazy { PgcEpisodeLauncher(this, networkManager) }

    private val registeredFragments = SparseArray<Fragment>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_home, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val tabLayout = view.findViewById<TabLayout>(R.id.tabLayout)
        viewPager = view.findViewById(R.id.viewPager)

        viewPager.adapter = object : FragmentStatePagerAdapter(
            childFragmentManager,
            BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT
        ) {
            override fun getCount(): Int = tabs.size
            override fun getItem(position: Int): Fragment = when (tabs[position].second) {
                VideoFeedFragment.FeedType.BANGUMI -> SeriesLaneFragment.newInstance(1)
                VideoFeedFragment.FeedType.CINEMA -> SeriesLaneFragment.newInstance(2)
                else -> VideoFeedFragment.newInstance(tabs[position].second)
            }
            override fun getPageTitle(position: Int): CharSequence = tabs[position].first

            override fun instantiateItem(container: ViewGroup, position: Int): Any {
                val f = super.instantiateItem(container, position) as Fragment
                registeredFragments.put(position, f)
                return f
            }

            override fun destroyItem(container: ViewGroup, position: Int, `object`: Any) {
                registeredFragments.remove(position)
                super.destroyItem(container, position, `object`)
            }
        }
        viewPager.offscreenPageLimit = 2
        tabLayout.setupWithViewPager(viewPager)
        val tabRow = tabLayout.getChildAt(0) as? ViewGroup
        for ((index, tab) in tabs.withIndex()) {
            if (tab.second != VideoFeedFragment.FeedType.BANGUMI && tab.second != VideoFeedFragment.FeedType.CINEMA) continue
            tabRow?.getChildAt(index)?.setOnLongClickListener {
                showSavedSeries(savedLauncher)
                true
            }
        }
        val initialTab = arguments?.getInt(ARG_INITIAL_TAB, 0) ?: 0
        if (initialTab in tabs.indices) {
            viewPager.currentItem = initialTab
        }
        val changeBatch = view.findViewById<View>(R.id.change_batch)
        changeBatch.isVisible = viewPager.currentItem == 0
        changeBatch.setOnClickListener {
            if (viewPager.currentItem == 0) refreshCurrentPage()
        }
        changeBatch.setOnKeyListener { _, key, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (key) {
                KeyEvent.KEYCODE_DPAD_DOWN -> (registeredFragments.get(0) as? VideoFeedFragment)?.enter() == true
                KeyEvent.KEYCODE_DPAD_LEFT -> (tabLayout.getChildAt(0) as? ViewGroup)?.getChildAt(0)?.requestFocus() == true
                else -> false
            }
        }
        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                changeBatch.isVisible = tab?.position == 0
            }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {
                refreshCurrentPage()
            }
        })
    }

    override fun refreshCurrentPage() {
        if (!isAdded || !::viewPager.isInitialized) return
        when (val f = registeredFragments.get(viewPager.currentItem)) {
            is VideoFeedFragment -> f.refresh()
            is SeriesLaneFragment -> f.refresh()
        }
    }

    companion object {
        private val tabs = listOf(
            "推荐" to VideoFeedFragment.FeedType.RECOMMEND,
            "兴趣" to VideoFeedFragment.FeedType.INTEREST,
            "热门" to VideoFeedFragment.FeedType.HOT,
            "番剧" to VideoFeedFragment.FeedType.BANGUMI,
            "影视" to VideoFeedFragment.FeedType.CINEMA,
            "超高清" to VideoFeedFragment.FeedType.UHD
        )

        private const val ARG_INITIAL_TAB = "initial_tab"

        fun startAt(name: String) = newInstance(tabs.indexOfFirst { it.first == name }.coerceAtLeast(0))

        fun newInstance(initialTab: Int = 0): HomeFragment = HomeFragment().apply {
            arguments = Bundle().apply { putInt(ARG_INITIAL_TAB, initialTab) }
        }
    }
}
