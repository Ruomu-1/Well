package com.ruomu.well.ui.sheet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruomu.well.data.APP_VERSION
import com.ruomu.well.data.PRIVACY_VERSION
import com.ruomu.well.ui.theme.BrandDark
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.TextMain

/**
 * 服务政策（应用内全文；第 1 版；文本由 AI 生成，按当前实现整理）。
 *
 * 写的是这个 App 「实际怎么做」，不是通用模板：
 * 单机可用、零第三方 SDK、自建服务器时数据在部署者手里。
 * 改代码时如果处理方式变了（比如以后加了崩溃上报、或者删数据的方式变了），这份文本必须跟着改——
 * 写在界面上却和实现对不上，比没有政策更糟。
 *
 * 同意流程沿用隐私政策的做法：
 * 登录页先同意（[requireReadToEnd] = true，滑到最底部才能点「我已看完，同意」）；
 * 已登录用户遇到政策更新也走同一条路（安全检测）：点开全文不算同意，
 * 要滑到最底部、点「我已看完，同意」后才记为已同意当前版；内容一屏放得下、没有可滑的地方时直接算看完。
 */
@Composable
fun PrivacySheet(
    onDismiss: () -> Unit,
    /** 为 true 时必须滑到最底部，底部按钮才可点（未登录同意 / 已登录遇政策更新时都用它）。 */
    requireReadToEnd: Boolean = false,
    confirmLabel: String = "我知道了",
    /** 底部按钮的动作；null = 只关闭。 */
    onConfirm: (() -> Unit)? = null,
) {
    val scroll = rememberScrollState()
    // 默认（不要求看完）一进来就可点；要求看完时等滑到底部才翻成 true
    var readEnd by remember { mutableStateOf(!requireReadToEnd) }
    if (requireReadToEnd) {
        LaunchedEffect(scroll) {
            snapshotFlow { scroll.maxValue to scroll.value }
                .collect { (max, value) ->
                    // 测量前 maxValue 是 Int.MAX_VALUE，先跳过；测量后 maxValue == 0 说明这一屏就放得下
                    // 全部内容（没有可滑的地方），直接算已看完——以前要求 maxValue > 0，这种时候会一直卡住（T11）
                    if (max != Int.MAX_VALUE && (max == 0 || value >= max)) readEnd = true
                }
        }
    }
    AppSheet(onDismiss = onDismiss, maxHeightFraction = 0.92f) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(scroll)
                .padding(horizontal = 20.dp),
        ) {
            SheetTitle("服务政策", "生效日期：2026-12-22 · 第 $PRIVACY_VERSION 版 · 适用于 $APP_VERSION")
            Spacer(Modifier.height(8.dp))
            Text(
                "本服务政策文本由 AI 生成，按本应用当前实际做法整理，供你了解信息处理方式；" +
                    "如与法律法规的强制性规定不一致，以法律法规为准。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = Muted,
            )
            Spacer(Modifier.height(10.dp))

            // 一句话概览：先给结论，细节在下面各节
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(BrandSoft)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Text("先看结论", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BrandDark)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Well 默认是一本只放在你手机里的打卡本：没填服务器，数据不会离开这台手机。" +
                        "只有你自己填了自建服务器，「同步」才会发生。" +
                        "应用里也不内置任何更新站点或反馈页：填了自建的更新站点才会去查版本，另填了反馈页地址才显示问题反馈入口。" +
                        "我们不放广告、不卖数据、不接统计或画像类第三方 SDK。",
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = BrandDark,
                )
            }

            Section("01", "这份政策管什么")
            Para(
                "《服务政策》（以下简称「本政策」）适用于 Well 应用（以下简称「本应用」）。" +
                    "本应用是一款以本机记录为主的个人打卡工具，可选连接你自己或朋友部署的服务器。" +
                    "本政策说清楚：使用过程中哪些信息会被处理、存在哪里、用来做什么、" +
                    "谁可以看到、保存多久，以及你如何查看、更正和删除它们。",
            )
            Para(
                "使用前请阅读并同意本政策：首次使用时，需要在登录页点开全文、滑到最底部，按钮「我已看完，同意」才能点。" +
                    "本政策更新后也按同样方式重新确认；不同意的话，请不要使用需要建立账号或记录数据的功能。",
            )

            Section("02", "谁来处理你的信息")
            Para(
                "· 单机模式（默认）：没有填写服务器地址时，任务、打卡、积分、随手记都只保存在你手机的应用私有目录里，" +
                    "开发者看不到、也拿不到任何一条，信息处理者就是你自己。\n" +
                    "· 自建服务器模式：如果你在「服务器地址」里填了自己或朋友部署的服务器，" +
                    "那台服务器上的数据由部署并管理它的人负责。开发者不运营任何服务器，也拿不到其中的数据。\n" +
                    "· 可选的「自动检查更新」（默认开启）：只有你在服务器面板里填写了自己或他人搭建的「更新站点地址」后，" +
                    "每次打开应用才会向该站点请求一份版本清单，只带 App 版本号与平台标识（android），认不出你是谁。" +
                    "没有填写地址时，应用不会发出任何这类请求。可在「我的」里关闭「自动检查更新」；" +
                    "关闭后只有你主动点「检查更新」时才会访问该站点。" +
                    "该站点由部署它的人自行搭建和托管，只托管安装包与版本说明，不是你的数据服务器，" +
                    "开发者不运营、也不接收其中的任何内容。",
            )

            Section("03", "会处理哪些信息")
            Para("只处理下面列出的信息；没有列出的，我们不会收集或读取：")
            Para(
                "· 账号信息：昵称、头像（底色加表情，或你主动选择/拍摄的一张照片）、身份码；" +
                    "手机号是选填的，绑定后只用于多一条找回账号的路径。\n" +
                    "· 密码：只保存不可逆的散列（PBKDF2-HMAC-SHA256，10 万轮，随机盐），不保存明文，也无法据此反推出密码。\n" +
                    "· 记录数据：任务标题、排期、任务图片（按天归属，每条任务每天最多 20 张）、" +
                    "打卡时间与补卡标记、漏做扣分、积分和连续天数。\n" +
                    "· 照片与相机：只有你在「从相册选」或「拍照」时，才会处理你当场选中的那一张（或刚拍的那一张），" +
                    "用于头像或任务图片。应用不会翻看相册里的其他照片，也不会在后台打开相机。" +
                    "图片会压缩后保存；启用服务器时，会同步一份到服务器。\n" +
                    "· 图片归属：普通传图与补卡传的图算上传当天；计划中的一次性待办完成时，图片统一归到实际完成那天。\n" +
                    "· 你写的内容：随手记，以及你与伙伴之间的聊天。\n" +
                    "· 时间与时区：设备上报的日期、时间和时区，用于把「今天」算准。\n" +
                    "· 反馈信息：反馈页是可选项——只有你在服务器面板填写了「反馈页地址」，「我的 → 问题反馈」入口才会出现；" +
                    "你主动点开并提交时，打开的是你填写的那个网页，页面会附带 App 版本号和平台（android）方便对照问题；" +
                    "内容由该网页的提供方接收和处理，开发者不接收。\n" +
                    "· 网络来源（仅在启用服务器后）：服务器会记下你最近一次登录/同步的来源 IP 地址，" +
                    "只用于限制密码试错次数，以及防止他人用大量错误密码把你的账号锁在门外。" +
                    "只保留最近一个，注销账号时一并删除。单机模式下不存在这一条。",
            )
            Para(
                "应用不会碰：通讯录、位置信息、通话记录、设备标识符（IMEI / OAID 等）、剪贴板内容；" +
                    "也不会在你没有点击选图或拍照时读取相册、开启相机。" +
                    "应用未申请通讯录、位置、相册、相机权限——选图走手机自带的选图器，拍照调用系统相机，App 只拿到你当场选中的那一张。",
            )

            Section("04", "信息用来做什么")
            Para(
                "· 记录和提醒你的任务，计算打卡积分与连续天数；\n" +
                    "· 在你启用服务器并登录时，换手机或重装后帮你把数据找回来；\n" +
                    "· 在你授权后，让伙伴之间互相看到打卡进度；\n" +
                    "· 处理你主动提交的问题反馈。",
            )
            Para(
                "我们不做广告，不做用户画像，不做推荐算法，也不会把你的数据出售或提供给任何第三方。" +
                    "唯一对外打交道的是你自己填写的更新站点与反馈页地址：由你或部署者自行搭建和托管，" +
                    "托管方（如有）只按要求分发安装包、版本清单与页面，拿不到你的任务、打卡或身份码。" +
                    "你自己填的数据服务器与开发者无关。",
            )

            Section("05", "信息存在哪里、保存多久")
            Para(
                "存在哪里：\n" +
                    "· 手机上：应用私有目录中的一个 JSON 文件，以及 images/ 目录下的 JPG 图片。" +
                    "文件里的登录通行证、密码散列、手机号和身份码会先用系统密钥库（AndroidKeyStore）加密再落盘；" +
                    "其余内容为明文。它们已从系统的云备份和换机直传中排除。\n" +
                    "· 服务器上（仅在你启用时）：同目录的 data.json 与 images/ 中的图片文件，也是明文可读，" +
                    "能登录这台服务器的人就能看到这些内容。请把它部署在你信任的机器上。\n" +
                    "· 传输：服务器地址以 https:// 开头时全程加密；以 http:// 开头时为明文，同一网络下可能被截获，" +
                    "只建议在自己信任的网络里这样用。登录、注册、注销这类需要携带密码的操作只允许 https 或本机 127.0.0.1，" +
                    "不会在 http 地址上进行。\n" +
                    "· 不使用 Cookie（本应用不是网页）。",
            )
            Para(
                "保存多久：\n" +
                    "· 不做「长期不登录就自动清除」：只要你还未注销，数据会一直保留，方便你随时回看。\n" +
                    "· 登录通行证：保存 30 天，连续 30 天不用即失效，需要重新输入密码。\n" +
                    "· 聊天与通知：按条数滚动保留，超出后删除最旧的——通知 2000 条、聊天 5000 条。\n" +
                    "· 任务图片：服务器只保留最近 3 天，到期自动删除服务器上的文件，并把对应编号从服务器那份任务记录中摘掉；" +
                    "手机里的图片和往天记录不会自动删除，可在「统计 → 点某天」自行回看或删除。",
            )
            Para(
                "删除与保留：\n" +
                    "· 删除任务：不再抹掉历史，只是把它标记为「已结束」，打卡记录、积分和图片都会保留；" +
                    "改名按一条新任务计算，旧任务转为已结束并保留原有记录。可在「统计 → 我的每个任务」和" +
                    "「我的 → 数据 → 本地任务」回看。\n" +
                    "· 选择性删除历史打卡记录：可在「统计 → 点某天」或「我的 → 数据 → 打卡记录」里，单独删除某条历史打卡。" +
                    "删除会移除该条打卡及其对应积分，并在同步时把一条仅含记录编号的删除标记发给服务器，" +
                    "让服务器上的同一条打卡一并删除；任务本身、当天图片以及已经生成的漏做扣分都不受影响。删除后不可恢复。\n" +
                    "· 清空所有数据：清除任务、打卡、积分、随手记、聊天和通知，并删除任务图片；头像保留" +
                    "（想换回默认可在换头像里点「恢复默认」），账号本身仍然存在。\n" +
                    "· 注销账号：删除账号、身份、任务（含图片）、打卡、积分、随手记、聊天、伙伴关系、头像照片，" +
                    "以及提交到这台数据服务器的反馈（如有），不可恢复；服务器上的图片也同时删除。" +
                    "提交到自建反馈网页或其他站点的内容不在这台数据服务器上，需按该站点的说明另行处理。",
            )

            Section("06", "谁会看到你的信息")
            Para(
                "默认没有任何人能看到。添加伙伴需要双方同意；成为伙伴后，对方默认也看不到你的任何进度——" +
                    "不是界面上藏起来，而是服务器连任务、进度和积分都不下发给对方。\n" +
                    "只有你在「让伙伴看我的任务和积分」里打开开关（或对某位伙伴单独打开）之后，对方才能看到：" +
                    "昵称、头像（包括你上传的照片）、连续天数、最近打卡时间，以及任务标题级别的细节和任务上的图片。" +
                    "任务图片跟随这个开关：开关没开时服务器不下发任务详情和图片；开关开着时，" +
                    "对方看「今天进度」也只能看到你今天的任务和今天这组图，往天的图即使仍在服务器保留期内也取不到" +
                    "（取图接口会核对是不是今天）。\n" +
                    "积分需同时满足两件事才会展示：上述开关开着，并且「我的 → 数据 → 积分」里的积分计算也开着。" +
                    "积分关闭时，服务器不下发积分字段，对方只能看到任务进度。\n" +
                    "身份码不会展示给伙伴：它是账号凭据的一半，请只告诉你想要添加的人。\n" +
                    "聊天只在你和对方之间传递；服务器为了投递会暂存聊天和通知，超出上限丢弃最旧的，不提供给第三方。\n" +
                    "本应用不会公开披露你的记录：不会公示给不特定的人，也不会被搜索引擎抓取。",
            )

            Section("07", "你的权利")
            Para(
                "· 查看：在「我的 → 数据」中查看本地任务、打卡记录和积分明细。\n" +
                    "· 更正：可修改昵称、头像（上传照片或恢复默认的底色加表情）、密码、手机号；任务和打卡可随时修改或撤销；" +
                    "任务图片可按天增删（任务面板修改今天的这一组，每天最多 20 张；往天的图片在「统计 → 点某天」回看或手动删除，删图不影响打卡记录）。\n" +
                    "· 删除：可选择性删除单条历史打卡记录（见第五节），也可清空所有数据或注销账号；" +
                    "只想删除头像照片，可在换头像里点「恢复默认」，或直接注销。\n" +
                    "· 注销账号：在「我的 → 账号 → 注销账号」操作。注销必须证明是本人，按账号情况分三种：" +
                    "1）连过服务器的账号：输入密码，由服务器核对（未设过密码的会先引导设置）；" +
                    "2）纯单机账号（从未与服务器建立过账号）：输入 6 位以上任意字符确认一次即可；" +
                    "3）同步过服务器、但当前未登录的账号（例如被另一台手机顶下线）：需要先重新登录，" +
                    "因为只有登录状态才能删除服务器上的那一份。\n" +
                    "· 撤回同意：清空数据并注销账号，即视为撤回同意；仅卸载应用不会删除服务器上的数据，请先在应用内注销。\n" +
                    "· 投诉：对本应用的信息处理有意见，可在「我的 → 问题反馈」中向反馈网页的提供方说明（需先填写反馈页地址）；" +
                    "仍无法解决或认为权益受到侵害，可向网信部门或当地市场监督管理部门举报。\n" +
                    "· 拒绝：不同意本政策时，请不要使用需要建立账号或记录数据的功能。",
            )

            Section("08", "我们如何保护信息")
            Para(
                "· 传输：地址为 https:// 时全程 TLS 加密。\n" +
                    "· 凭据：密码使用 PBKDF2-HMAC-SHA256（10 万轮迭代 + 16 字节随机盐）保存散列，核对时采用恒定时间比较；" +
                    "登录后发放随机通行证（192 位，30 天不用失效，使用中自动续期），服务器只认通行证；" +
                    "连续输错密码会锁定一段时间。\n" +
                    "· 访问控制：开发者不运营服务器；自建服务器的环境安全需要部署者自行配置" +
                    "（系统账户密码、防火墙等，请勿直接裸露在公网）。手机端依赖系统沙箱（其他应用无法读取应用私有目录）和你的锁屏。\n" +
                    "· 如实说明做不到的部分：手机和服务器上的数据（含任务图片、头像照片等 JPG 文件）均为明文存储，" +
                    "没有做存储加密，也没有做去标识化。手机丢失或设备被他人使用时，数据可能被看到——" +
                    "请设置锁屏，并及时修改密码或注销。\n" +
                    "· 若发生泄露、篡改或丢失：自建服务器的部署者应在应用的「通知」中说明情况、影响范围和应对方式；" +
                    "手机本地的问题，应用只能提示，无法远程处理。",
            )

            Section("09", "未成年人保护")
            Para(
                "本应用不面向 14 周岁以下儿童单独提供服务。若你未满 14 周岁，" +
                    "请在监护人陪同下阅读本政策，并在监护人同意后使用。",
            )

            Section("10", "政策更新与联系我们")
            Para(
                "本政策会随版本更新，当前为第 $PRIVACY_VERSION 版（App 版本 $APP_VERSION）。" +
                    "发生实质性变更时：未登录状态下，下次打开需要在登录页点开全文、滑到最底部看完才能点同意继续；" +
                    "已登录状态下不弹窗，「我的」页「服务政策」那一行和底部「我的」图标上会出现红点，" +
                    "点开全文、滑到最底部看完并点「我已看完，同意」后才算同意，红点才会消失" +
                    "（只点开没看完、没滑到底确认的，不算同意，红点也还在）。\n" +
                    "有疑问、想行使上述权利，或想确认某条数据存在哪里：请点「我的 → 问题反馈」在反馈页面上填写（需先填写反馈页地址）；" +
                    "还没填写反馈页地址或网页打不开时，可联系为你部署服务器 / 站点的人，或请帮你安装应用的人代为转达。",
            )

            Section("11", "其他说明")
            Para(
                "· 生成方式：本服务政策文本由 AI 生成，按本应用当前实现整理，供你了解信息处理方式；" +
                    "如与法律法规的强制性规定不一致，以法律法规为准。\n" +
                    "· 跨境：本应用自身不向境外提供任何信息；「检查更新」与「问题反馈」只连接你自己填写的更新站点 / 反馈页地址" +
                    "（未填写则不发起请求、不显示入口），该站点是否位于境外取决于你或部署者的选择。可能出现出境的情形，" +
                    "是你自己把数据服务器、更新站点或反馈页地址填成了境外的机器——那是你或部署者自己的选择，" +
                    "开发者不是提供方；如你需要为自建部署做合规，请自行确认相应安排。\n" +
                    "· 个人信息保护负责人：本应用未单独设置负责人，处理者就是第二节写明的那个主体——" +
                    "单机模式下是你自己，自建服务器模式下是部署并管理那台机器的人；开发者没有指定其他主体为这些信息负责。",
            )

            Spacer(Modifier.height(10.dp))
        }
        SheetFooter {
            if (requireReadToEnd && !readEnd) {
                Text(
                    "请滑到最底部看完，下面的按钮才能点",
                    fontSize = 12.sp,
                    color = Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
            }
            PrimaryButton(confirmLabel, enabled = readEnd) {
                if (onConfirm != null) onConfirm() else onDismiss()
            }
        }
    }
}

@Composable
private fun Section(no: String, title: String) {
    Spacer(Modifier.height(20.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(BrandSoft)
                .padding(horizontal = 7.dp, vertical = 2.dp),
        ) {
            Text(no, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BrandDark)
        }
        Spacer(Modifier.width(8.dp))
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
    }
    Spacer(Modifier.height(7.dp))
}

@Composable
private fun Para(text: String) {
    Text(
        text = text,
        fontSize = 13.sp,
        lineHeight = 21.sp,
        color = TextMain,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}
