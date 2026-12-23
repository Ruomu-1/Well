package com.ruomu.well

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.ruomu.well.domain.DEFAULT_THEME
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.service.TaskReminder
import com.ruomu.well.domain.normalizeHex
import com.ruomu.well.domain.paletteOf
import com.ruomu.well.ui.WellApp
import com.ruomu.well.ui.common.LocalImageRequester
import com.ruomu.well.ui.common.LocalImageVersion
import com.ruomu.well.ui.theme.GlassRoot
import com.ruomu.well.ui.theme.GlassState
import com.ruomu.well.ui.theme.Palette
import com.ruomu.well.ui.theme.WellTheme

class MainActivity : ComponentActivity() {

    private val vm: WellViewModel by viewModels()

    /**
     * 系统栏图标颜色：整个 App 恒为浅色界面（液态玻璃开启后也是干净浅白），一律用深色图标
     * （不跟着系统深色模式走）。
     */
    private fun applySystemBars() {
        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(transparent, transparent),
            navigationBarStyle = SystemBarStyle.light(transparent, transparent),
        )
    }

    override fun onStart() {
        super.onStart()
        // 回到前台重排一次任务快结束提醒：系统清理闹钟 / 改了时间 / 权限变化后都能自愈
        TaskReminder.sync(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 冷启动第一帧就用用户选的主题色：在 setContent 之前套上，
        // 否则会先画一帧默认紫再跳到选的颜色，看起来像闪了一下。
        Palette.apply(paletteOf(vm.data.profile?.themeColor.orEmpty()))
        // 液态玻璃：设备级界面偏好，同样在 setContent 前读入，避免先闪一帧白卡灰底。
        GlassState.loadFrom(this)
        applySystemBars()

        setContent {
            val hex = normalizeHex(vm.data.profile?.themeColor.orEmpty()) ?: DEFAULT_THEME
            // 换了主题（或清空数据回到默认）时整棵树跟着重组
            LaunchedEffect(hex) { Palette.applyHex(hex) }
            WellTheme {
                // 整体背景：液态玻璃开着时铺渐变，所有页面 / 面板都透在它上面；
                // 关着时画原来的浅灰底，跟以前一模一样。
                GlassRoot {
                    // 图片：界面按版本号重新解码文件；本机没有的图交给 vm 去服务器拉。
                    // 放在这里而不是 WellApp 里：登录页、聊天室这些提前 return 的分支也要能显示头像照片。
                    val requestImage = remember(vm) { { id: String -> vm.requestImage(id) } }
                    CompositionLocalProvider(
                        LocalImageVersion provides vm.imageVersion,
                        LocalImageRequester provides requestImage,
                    ) {
                        WellApp()
                    }
                }
            }
        }
    }
}
