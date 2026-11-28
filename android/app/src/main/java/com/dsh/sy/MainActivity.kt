package com.dsh.sy

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.appbar.MaterialToolbar

class MainActivity : AppCompatActivity() {

    private lateinit var toolbar: MaterialToolbar
    private lateinit var toolbarGlass: LiquidGlassFrame
    private lateinit var navBar: LiquidNavBar
    private lateinit var viewPager: ViewPager2
    private lateinit var pagerAdapter: PagerAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        toolbar      = findViewById(R.id.toolbar)
        toolbarGlass = findViewById(R.id.toolbarGlass)
        navBar       = findViewById(R.id.navBar)
        viewPager    = findViewById(R.id.viewPager)
        pagerAdapter = PagerAdapter(this)

        // 玻璃面板 / 导航镜片都把色雾背景当取景源；导航栏还要拿页面内容做放大
        val aurora = findViewById<AuroraBackground>(R.id.aurora)
        toolbarGlass.backdrop = aurora
        navBar.backdrop = aurora
        navBar.content = viewPager

        // 主题为 NoActionBar，这里手动挂上 M3 顶栏（承载 overflow 菜单）
        setSupportActionBar(toolbar)

        applyWindowInsets()

        viewPager.adapter = pagerAdapter

        // 拖动/点按导航 → 切页
        navBar.onSelected = { index -> viewPager.setCurrentItem(index, true) }

        // 左右滑页 → 镜片跟着走
        viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                navBar.setCurrent(position, animate = true)
            }
        })
    }

    /**
     * 全面屏适配。
     *
     * Android 15(API 35) 起，targetSdk 35 的应用会被系统强制全面屏：内容会画进
     * 状态栏 / 挖孔 / 手势条底下，低版本则不会 —— 这正是「新系统上顶栏顶进状态栏、
     * 底栏点不到」的原因。这里显式声明全面屏，再把系统栏占用的区域用 padding
     * 让出来，各版本表现就一致了。
     */
    @Suppress("DEPRECATION")   // statusBarColor/navigationBarColor 在 API 35 标记过时，但仍是 core 库下唯一可用的透明化手段
    private fun applyWindowInsets() {
        // 声明为全面屏：内容延伸到系统栏后面（Android 15 对 targetSdk 35 本来就是强制的，
        // 这里显式声明，保证低版本上行为也一致），再由下面的 insets 把系统栏区域补回来
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // 系统栏透明，透出顶栏/底栏自己的背景色
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        // 关掉 Android 10+ 导航栏的自动对比度压暗
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        val root = findViewById<View>(R.id.root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            // systemBars：状态栏/导航栏/手势条；displayCutout：挖孔、刘海（横屏时在左右两侧）
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            // 键盘弹出时也要让出底部，否则输入框会被键盘盖住
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())

            // 玻璃顶栏/底栏是悬浮胶囊，用 margin 让位（padding 会把胶囊内部压扁），
            // 背景色雾继续铺满整个窗口，玻璃压在系统栏区域上才有通透感
            toolbarGlass.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin   = bars.top + dp(8)
                leftMargin  = bars.left + dp(12)
                rightMargin = bars.right + dp(12)
            }

            navBar.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = maxOf(bars.bottom, ime.bottom) + dp(12)
                leftMargin   = bars.left + dp(12)
                rightMargin  = bars.right + dp(12)
            }

            viewPager.updatePadding(left = bars.left, right = bars.right)

            insets
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        val et: EditText = pagerAdapter.at(viewPager.currentItem).inputView() ?: run {
            Toast.makeText(this, "当前页没有输入框", Toast.LENGTH_SHORT).show()
            return true
        }

        when (item.itemId) {
            R.id.action_copy -> {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("sy", et.text.toString()))
                Toast.makeText(this, "已拷贝", Toast.LENGTH_SHORT).show()
            }

            R.id.action_paste -> {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val text = cm.primaryClip?.getItemAt(0)?.text?.toString()
                if (text != null) et.setText(text)
            }

            R.id.action_clear -> et.setText("")
        }
        return true
    }

    private class PagerAdapter(activity: AppCompatActivity) : FragmentStateAdapter(activity) {

        private val fragments = listOf(
            BeastFragment(),
            HashFragment(),
            FileFragment(),
            CodeFragment(),
            RadixFragment()
        )

        override fun getItemCount(): Int = fragments.size

        override fun createFragment(position: Int): androidx.fragment.app.Fragment = fragments[position]

        fun at(position: Int): BaseFragment = fragments[position]

        companion object {
            fun indexOf(itemId: Int): Int = when (itemId) {
                R.id.nav_hash  -> 1
                R.id.nav_file  -> 2
                R.id.nav_code  -> 3
                R.id.nav_radix -> 4
                else           -> 0
            }
        }
    }
}
