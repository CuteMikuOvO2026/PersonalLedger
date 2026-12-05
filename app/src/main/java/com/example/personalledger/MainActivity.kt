package com.example.personalledger

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import java.util.Locale
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.example.personalledger.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    /** -1 表示尚未选中任何项；首次进入时由 [selectTab] 切到首页。 */
    private var selectedNavIndex = -1

    override fun attachBaseContext(newBase: Context) {
        // 锁定中文文案（本项目的字符串资源全部是中文），并把 fontScale 固定为 1.0f。
        //
        // 界面字号全部按 1.0× 设计：跟随系统「字体大小」会让首页卡片 / 列表行与底部
        // TabLayout 一起放大，而分段式 TabLayout 的 pill 高度依赖硬编码的
        // `tabIndicatorHeight`（必须等于 TabLayout 完整高度，见 styles.xml 说明），
        // 无法随字体自适应，放大后会出现错位与文字裁切。
        //
        // 2026-09-23：曾短暂改为「尊重系统设置 + 上限 1.3×」，实测大字体下界面明显偏大
        // 并伴随异常，按用户要求回退为固定 1.0×。要重新放开缩放，需先重构 Tab 的高度约束。
        val configuration = Configuration(newBase.resources.configuration).apply {
            setLocale(Locale.CHINESE)
            fontScale = 1.0f
        }
        super.attachBaseContext(newBase.createConfigurationContext(configuration))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Lock the entire app to Chinese locale
        Locale.setDefault(Locale.CHINESE)
        enableEdgeToEdge()

        window.statusBarColor = Color.TRANSPARENT
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 标题栏不做玻璃，背景透明；右上角使用系统默认的三点菜单按钮。
        binding.toolbar.background = null

        setSupportActionBar(binding.toolbar)
        // 标题栏不再显示应用名：顶部只保留右侧的操作入口，页面标题由各页自己承担
        // （首页是「最近记录」、报表页是「数据报表」），避免同一个名字在屏幕上出现两次。
        supportActionBar?.setDisplayShowTitleEnabled(false)

        LiquidGlass.attach(
            view = binding.bottomNavView,
            cornerRadiusDp = 34f,
            elevationDp = 10f,
            intensity = LiquidGlass.Intensity.Bold
        )

        binding.navItemHome.setOnClickListener { selectTab(TAB_HOME) }
        binding.navItemReport.setOnClickListener { selectTab(TAB_REPORT) }
        binding.navItemAssistant.setOnClickListener { selectTab(TAB_ASSISTANT) }

        if (savedInstanceState == null) {
            selectTab(TAB_HOME)
        } else {
            // 进程重建 / 旋转屏幕后，FragmentManager 会恢复当前页面；
            // 这里只恢复导航栏的选中态与副标题，不重新替换 Fragment。
            val restored = savedInstanceState
                .getInt(KEY_SELECTED_NAV, TAB_HOME)
                .coerceIn(TAB_HOME, TAB_ASSISTANT)
            selectedNavIndex = restored
            applyNavSelection(restored)
            supportActionBar?.subtitle = getString(subtitleFor(restored))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(KEY_SELECTED_NAV, selectedNavIndex.coerceAtLeast(TAB_HOME))
        super.onSaveInstanceState(outState)
    }

    /** 更新导航栏选中态，并切换到对应页面。 */
    private fun selectTab(index: Int) {
        if (index == selectedNavIndex) return
        selectedNavIndex = index
        applyNavSelection(index)
        when (index) {
            TAB_REPORT -> switchTo(ReportFragment(), R.string.nav_report)
            TAB_ASSISTANT -> switchTo(AssistantFragment(), R.string.nav_assistant)
            else -> switchTo(HomeFragment(), R.string.nav_ledger)
        }
    }

    private fun applyNavSelection(index: Int) {
        binding.navItemHome.isSelected = index == TAB_HOME
        binding.navItemReport.isSelected = index == TAB_REPORT
        binding.navItemAssistant.isSelected = index == TAB_ASSISTANT
    }

    private fun subtitleFor(index: Int): Int = when (index) {
        TAB_REPORT -> R.string.nav_report
        TAB_ASSISTANT -> R.string.nav_assistant
        else -> R.string.nav_ledger
    }

    /** 用轻量淡入淡出（crossfade）替换当前页面，比滑动手势更顺滑。 */
    private fun switchTo(fragment: androidx.fragment.app.Fragment, subtitleRes: Int) {
        supportActionBar?.subtitle = getString(subtitleRes)
        supportFragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            .setCustomAnimations(R.anim.fade_in, R.anim.fade_out, R.anim.fade_in, R.anim.fade_out)
            .replace(R.id.fragment_container, fragment)
            .commit()
    }

    private companion object {
        const val TAB_HOME = 0
        const val TAB_REPORT = 1
        const val TAB_ASSISTANT = 2
        const val KEY_SELECTED_NAV = "selected_nav_index"
    }
}
