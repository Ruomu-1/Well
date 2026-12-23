// Well-1.0 · 服务器（中转站）
//
// 默认监听 0.0.0.0：反代 / 隧道 / 容器端口映射才能把连接转进来（绑回环就只有本机连得上）。
// 启动时打印的是**部署者自己要用的那个地址**：设了 DX_PUBLIC_URL 就打印它，没设就打印本机地址。
// 云上部署：DX_HOST=127.0.0.1 绑本机回环、前面挂一层 HTTPS 反向代理，App 里的地址填那个 https 域名。
//
// **只有一条线：对外一律 https**。
// 这个产品里只有三种人：**用户**（装 App，填一个地址）、**部署服务器的人**（拿到地址交出去）、**服务器**。
// 没有「局域网」这种部署形态 —— 地址由部署服务器的人提供，用户照抄；http 只在部署者本机自测时出现，
// 不是一种可以发给别人用的地址。域名、证书、DNS、反向代理 / 隧道全是部署者自己的事，
// 这个软件只负责「把那个域名接住并当成对外地址用起来」（`DX_PUBLIC=1` + `DX_PUBLIC_URL`）。
// 这套接口走明文 HTTP，也没有防重放的传输层保护：http 直接开到公网等于把所有人的聊天和身份凭据挂在公网上。
//
// 用法：node server.mjs          （数据存在同目录 data.json）
//   环境变量 DX_HOST=监听地址（默认 0.0.0.0，云上填 127.0.0.1）  DX_PORT=端口（默认 8787）  DX_DATA=数据文件路径（测试时用）
//   DX_TRUST_PROXY=1（挂在反向代理后面时置 1，限流按 X-Forwarded-For 的**最后一段**算真实来源 ——
//                     最后一段是离你最近的那层代理亲手追加的，客户端伪造不了；别取第一段，那是客户端自带的）
//   DX_CORS_ORIGIN=https://…（要给浏览器页面用时才开；App 不需要跨域头）
//   DX_LOGIN_RATE=每分钟每个来源最多试几次登录（默认 20）
//   DX_DEBUG=1（排查问题时让日志带上完整的拒绝原因；默认只记「拒绝」两个字，不带原因）
//
// 的运维开关（全部有默认值，什么都不设就是最省事的那套）：
//   DX_BACKUP=0                    关掉自动备份（默认开）
//   DX_BACKUP_DIR=<目录>           备份放哪儿（默认 data.json 同目录的 backups/）
//   DX_BACKUP_INTERVAL_H=<小时>    多久备一份（默认 6；0 = 每次写盘都备，测试用）
//   DX_BACKUP_KEEP=<份数>          最多留几份（默认 14，超了删最旧的）
//   DX_LOG=0                       日志不落文件（默认落 logs/server-YYYY-MM-DD.log，控制台照打）
//   DX_LOG_DIR=<目录>              日志放哪儿（默认 data.json 同目录的 logs/）
//   DX_LOG_KEEP_DAYS=<天数>        日志留几天（默认 14，0 = 不清）
//   DX_ADMIN_KEY=<口令>            管理页口令（不设则用同目录 admin-key.txt，没有就自动生成一个）
//   DX_ALLOW_CODES=CODE1,CODE2     身份白名单（不设 / 空 = 不限制；设了之后名单外一律不受理：
//                                  新登记拒、登录拒、已登录的通行证也立刻失效）
//   DX_CHAT_KEEP_DAYS=<天数>       聊天和通知留几天（默认 90，0 = 不清理）
//   DX_PRUNE_INTERVAL_H=<小时>     清理（聊天通知 + 过期日志）多久跑一次，默认 24，
//                                  一般不用设（测试用；<= 0 按 24 小时算）
//
// 公网部署（域名 / 证书 / 反向代理由部署者自己做，软件负责把域名用起来）
//   DX_PUBLIC=1                    声明「这台服务器上公网了」。会强制三件事：
//                                    ① 必须显式设 DX_ADMIN_KEY（自动生成的 admin-key.txt 和口令在一个抽屉里）；
//                                    ② DX_PUBLIC_URL 必须**显式设置**且是 https://（不设同样拒绝启动；
//                                       填 http 更不行 —— App 对 http + 域名是直接拒绝的）；
//                                    ③ 等价 DX_TRUST_PROXY=1（限流按 X-Forwarded-For 的**最后一段**算，别让所有人共用一个额度；
//                                       最后一段是代理亲手追加的，伪造第一段没有用）。
//   DX_PUBLIC_URL=https://域名      对外地址，启动时打印成「手机请填：<这个>」，并据此拼管理页链接。
//                                  只填它、不设 DX_PUBLIC 是允许的（只是想让打印出来的地址好抄一点）。
//   DX_NO_ASK=1                    启动时不要问「对外域名」那一句（systemd / Docker 里本来就自动不问）
//
// 只读管理页：浏览器打开 http://<本机IP>:8787/admin，在页面上输入管理口令（没设 DX_PUBLIC 时启动会打印口令；
// 公网模式只打「管理口令：已设置（DX_ADMIN_KEY）」，口令就是你自己设的那串）。口令不再拼进地址
// （?key= 这条路整体删除：口令拼在地址里会进浏览器历史和反代的 access log）；命令行可用请求头 x-admin-key。
// 容器部署：见同目录 Dockerfile / docker-compose.yml。
//
// 的数据安全约定：data.json 落盘权限 0600；读坏了先改名留档（data.json.corrupt-…）再按空库启动，
// 绝不静默覆盖；注销账号先把改动写在副本上、写盘成功了才生效。
//
// 安全模型（按公网场景设计）：
//  - 第一次同步 = 登记，服务器发一张"通行证"（token）；**登记过的身份之后每个请求都必须带通行证**
//  - 「恢复身份」（换手机）：身份码 + 密码明文登录，服务器自己算一遍散列核对；错 10 次锁 10 分钟
//  - 登录失败一律回同一句话（不告诉对方"这个手机号 / 身份码存不存在"），并且单独限流
//  - 自己账号的数据（任务 / 打卡 / 积分）按手机报上来的"今天 / 现在几点 / 时区"算，服务器自己的时钟只用来记日志；
//    但**看伙伴**不看请求里报的钟：服务器每次 sync 都记下各账号的时区，「对方今天」一律用
//    服务器时钟 + 对方登记的时区算（以前把 today 报成昨天就能看到对方昨天的图）
//  - 任务 / 打卡只传变化（哈希对得上就不重传）；通知 / 聊天只传上次之后的新内容
//  - 伙伴能不能看到我的任务，由服务器把关：没许可就不把任务发给对方（见「伙伴许可」一节）
import http from 'node:http'
// 多了运维用的几个：备份要 copyFileSync / 建目录，日志要 appendFileSync / 删过期文件，
// 管理页要 readdirSync / statSync 报备份份数与 data.json 字节数
import {
  appendFileSync,
  chmodSync,
  copyFileSync,
  existsSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  renameSync,
  statSync,
  unlinkSync,
  writeFileSync,
} from 'node:fs'
import { pbkdf2Sync, randomBytes, timingSafeEqual } from 'node:crypto'
import { networkInterfaces } from 'node:os'
import { dirname, join } from 'node:path'
// 用它在启动前问一句「对外域名」（见 [askPublicUrl]）
import { createInterface } from 'node:readline'
import { fileURLToPath } from 'node:url'

const HERE = dirname(fileURLToPath(import.meta.url))
/**
 * 监听地址（默认改成 0.0.0.0）。
 *
 * 以前默认 127.0.0.1 —— 那是「手机插数据线 + adb reverse」时代的默认值。
 * 现在前面一定有一层反代 / 隧道 / 容器端口映射，默认值必须让那层转得进来，否则外面根本连不上。
 * `DX_HOST=127.0.0.1` 绑回环、前面挂 HTTPS 反向代理仍然是对外部署的标准姿势。
 */
const HOST = process.env.DX_HOST || '0.0.0.0'
const PORT = Number(process.env.DX_PORT || 8787)
const DATA_FILE = process.env.DX_DATA || join(HERE, 'data.json')
/** 同一个人对同一个伙伴，两次「鼓励 / 夸奖」之间的最小间隔（毫秒） */
const URGE_COOLDOWN_MS = 30_000
const MAX_MESSAGES = 2000
const MAX_CHATS = 5000
/** 用户从 App 里提交的反馈最多存多少条（超了丢最老的） */
const MAX_FEEDBACK = 2000
/** 通行证有效期：30 天不动就失效，每次用都续 */
const TOKEN_TTL_MS = 30 * 24 * 3600_000
/** 同一个来源每分钟最多多少个请求 */
const RATE_LIMIT = 600
const RATE_WINDOW_MS = 60_000
/**
 * 「加伙伴」按**发起人**单独限流：60 秒内最多 10 次。
 *
 * 为什么要单独收紧：这个接口会如实告诉你「这个身份码 / 手机号有没有人用」
 * （找不到就说没找到——这一句不能改成「申请已发出」，否则输错号的人会白等），
 * 而全局限流 600 次/分钟拿它去枚举一个 8 位身份码也够快了。
 * 收紧到 10 次/分钟后，靠它枚举基本不可行。
 */
const PARTNER_RATE_LIMIT = 10
const PARTNER_RATE_WINDOW_MS = 60_000
/**
 * 单个账号的条数上限。超了**不写入这一类的数据**，但也**不拒绝整次同步**——
 * 截断等于悄悄丢掉用户的记录（不可接受），而整次拒绝会让聊天、伙伴、通知一起停摆
 * 现在的口径：跳过这一类、把事实上报给客户端（见 [noteQuota]）。
 */
const MAX_USER_TASKS = 5000
const MAX_USER_CHECKINS = 50_000
const MAX_USER_POINTS = 50_000
/**
 * 已删除打卡记录的墓碑上限：只留最近这么多条记录编号，
 * 和客户端 `MAX_CHECKIN_TOMBSTONES` 相同；超了丢最旧的（和聊天 / 通知一个口径）。
 */
const MAX_CHECKIN_TOMBSTONES = 5000
/**
 * 图片。二进制单独放 `images/` 目录，data.json 只存索引（`db.images[id]`），
 * 不把图片塞进 data.json —— 否则每次写盘、每次备份都会把几十 MB 的 Base64 一起搬一遍。
 *
 * - 单张：客户端压到 300KB 以内再传，这里放宽到 800KB，给不同压缩实现留余量；
 * - 每个账号图片总量（含头像 + 任务图片）默认 60MB（`DX_IMAGE_QUOTA_MB` 可调，自检用）；
 * - 任务图片服务器只保留最近 3 天（`DX_TASK_IMAGE_TTL_MS` 可调，自检用），
 *   到期由 [pruneImages] 删文件、删索引、并从任务按天的 `dayImages` 里摘掉那个编号；
 * - 头像不自动过期，换头像 / 注销时删旧的。
 * - 只收 JPG（文件头 FFD8FF）：客户端统一压成 JPG；别的格式一律拒绝，别让这里变成任意文件仓。
 */
const MAX_IMAGE_BYTES = 800 * 1024
const MAX_TASK_IMAGES = 20
const IMAGE_ID_RE = /^[A-Za-z0-9_-]{6,64}$/
const IMAGE_QUOTA_MB = Math.max(1, Math.floor(numEnvEnv(process.env.DX_IMAGE_QUOTA_MB, 60)))
const MAX_USER_IMAGE_BYTES = IMAGE_QUOTA_MB * 1024 * 1024
const TASK_IMAGE_TTL_MS = (() => {
  const raw = Number(process.env.DX_TASK_IMAGE_TTL_MS)
  if (Number.isFinite(raw) && raw > 0) return raw
  return 3 * 24 * 3_600_000
})()
/** `numEnv` 在这个文件后面才定义：这里先用同口径的本地小函数，避免 TDZ（见文件尾部自检） */
function numEnvEnv(raw, dflt) {
  const n = Number(raw)
  return Number.isFinite(n) && n > 0 ? n : dflt
}
/** 排查时置 1：日志里带上完整的拒绝原因（默认只记「拒绝」） */
const DEBUG = process.env.DX_DEBUG === '1'
/** 「恢复身份」密码连错多少次锁多久 */
const LOGIN_MAX_FAILS = 10
const LOGIN_LOCK_MS = 10 * 60_000
/**
 * **写入**散列时的迭代次数上限：只有 [strongEnoughHash] 读它。
 *
 * 客户端固定用 10 万轮（`Identity.hashPassword`），留 2 倍余量就够。放到 200 万等于给
 * 自造客户端一个 CPU 放大面 —— 实测 10 万轮 25 毫秒、200 万轮 248 毫秒，改一下散列串里的数字
 * 就能让一个请求占住事件循环四分之一秒，几十个请求就把所有人的同步堵死。
 */
const MAX_ITERATIONS = 200_000

/**
 * **校验**散列时的迭代次数上限：只有 [verifyPassword] 读它。**和上面那个数故意不同**。
 *
 * 两个判据本来是两件事，之前被耦合在同一个常量上，于是把上限从 200 万降到 20 万时
 * **直接锁号**：库里那些用 `v2.300000.…` 存下来的账号，用正确密码也登不上了
 * （QA 实测：30 万轮的储值 → 「密码不对」；10 万 / 20 万 → 正常）。
 *
 * - 写入侧（[MAX_ITERATIONS] = 20 万）问的是「**别人**能不能让我算 200 万轮」——他发什么我就算什么；
 * - 校验侧（本常量 = 200 万）问的是「**库里已经存着的**散列得能验出来」——轮数是历史事实，
 *   不能因为我们现在不想算那么多就把老账号锁在门外。轮数来自 `data.json`（写入已过闸 + 需要有效通行证），
 *   不是请求里随便填的，所以放宽到 200 万不会变成放大器；客户端那边的闸也是这个数量级。
 */
const MAX_VERIFY_ITERATIONS = 2_000_000

/**
 * 接口版本。
 *
 * **客户端靠它决定能不能省略字段**：同步只在身份码变化时才带 `code`，
 * 而老**服务端**没有「没带就沿用原值」这条兜底，会把不带身份码的请求
 * 判成「身份码格式不对」——于是老服务端上会出现「成功一次、失败一次」的交替。
 * 客户端把这里回的版本记进本机（`serverApiVersion`），只有 >= 2 才敢省略。
 *
 * **反过来不能强制要求**：老客户端不知道这个键，仍然必须能正常用。
 * 所以这里只加、不校验，永远是向后兼容的。
 *
 * 3：`share` 多了一个 `points`，表示「给不给伙伴看积分」。
 * 老客户端不带这一项 → 按 true（和以前一样，任务与积分同一个开关）。
 *
 * 4：新增图片接口（`/api/imageUpload` / `/api/imageGet` / `/api/imageDelete`）、
 * 任务 `images` 与资料 `avatarImage`。客户端只在 `apiVersion >= 4` 时才会上传图片；
 * 老客户端不带 `avatarImage`、也不认识图片接口，一切照旧（纯加法）。
 *
 * 5：任务图片改为按天归属 `dayImages`（`{ "yyyy-MM-dd": [编号…] }`，每天最多 20 张），
 *   伙伴视图只下发**对方今天**那组；`/api/imageGet` 收到 `today` / `tz`，伙伴取任务图时
 *   也核对「这张图挂在对方今天的任务上」（往天的图即使还在 3 天保留期内也取不到）。
 *   老客户端只发平铺 `images`：按这次同步的今天归到当天，伙伴照常能看到今天的图。
 *
 * 6：打卡记录支持用户选择性删除。新客户端同步时可带 `deletedCheckIns`
 *   （只含记录编号的墓碑数组），服务器并入 `user.deletedCheckIns` 并把这些编号从
 *   `user.checkIns` 里滤掉，登录时随整份数据一起回给新手机；`/api/clear` 一并清空。
 *   老客户端不带这个字段，一切照旧；墓碑只是多存一份编号，不影响任何老接口。
 *
 * 7：自定义打卡周期。任务多了第三种类型 `kind: "cycle"`，同步顶层多了
 *   `cycle`（当前周期设置）与 `cycleHistory`（旧设置，按生效日 `from` 分段）；打卡记录多了
 *   `late`（打卡当时冻结的迟到标签，true/false，老记录没有）。服务端只在客户端报
 *   `apiVersion >= 7` 时才收周期设置；伙伴视图按对方周期设置 + 服务器时钟只下发对方
 *   今日页要做的周期任务（休息日不传），连续天数按周期规则算（跳过休息日、补卡不算有卡）。
 *   老客户端不带这些字段、也不认识 `kind: "cycle"`，一切照旧。
 */
const API_VERSION = 7

/**
 * 服务端版本（Well-1.0）。
 *
 * 与客户端 `APP_VERSION` 同号对齐。
 * 对外兼容性仍只看 [API_VERSION] —— 这次一条接口都没删、没改（仍为 7），老客户端照旧能用。
 * 读法：启动横幅、`/ping` 回包里的 `version`、只读管理页副标题都显示这个值。
 */
const SERVER_VERSION = 'Well-1.0'

/** 自定义打卡周期：合法范围与时间窗口，和客户端 `Model.kt` / `Cycle.kt` 一致 */
const CYCLE_MIN_DAYS = 2
const CYCLE_MAX_DAYS = 31
const CYCLE_EARLY_MS = 20 * 3_600_000 // 截止前 20 小时起显示 / 可提前打卡
const CYCLE_LATE_MS = 3 * 3_600_000 // 截止后 3 小时内算迟到完成
const CYCLE_MAX_SLOTS = 2000 // 一份设置最多几条安排（防超大包撑爆 data.json）
const CYCLE_MAX_HISTORY = 200 // 最多保留多少份历史设置（多套模式 × 各自历史）
const CYCLE_HM_RE = /^([01]\d|2[0-3]):[0-5]\d$/
/**
 * 登录单独限流：每个来源每分钟最多试几次。
 * 全局限流是 600/分钟，拿来枚举手机号足够了（一天 86 万次），所以这条要单独收紧。
 * 自检脚本会把它调高，别让用例互相挤掉。
 */
const LOGIN_RATE_LIMIT = Number(process.env.DX_LOGIN_RATE || 20)
/**
 * 挂在 Nginx / Caddy 后面时置 1：限流按 X-Forwarded-For 的**最后一段**算真实来源。
 * 最后一段是贴着你自己的那层反向代理亲手追加的（Nginx `$proxy_add_x_forwarded_for` 把真实来源追加在末尾，
 * `$remote_addr` 则整段覆盖），客户端自带的值只会在前半段，伪造它绕不过限流。
 *
 * **改成 `let`**：公网模式（`DX_PUBLIC=1`）会把它强制打开（见 [enforcePublicMode]）——
 * 反代后面所有人的 remoteAddress 都是 127.0.0.1，不按转发头算就等于全人类共用一个额度。
 * 赋值发生在 `server.listen` 之前，而它只在**请求处理时**被读（[clientIp] / [requestProto]），
 * 所以在这里改是安全的；`const` 改成 `let` 就是为了这一处。
 */
let TRUST_PROXY = process.env.DX_TRUST_PROXY === '1'
/**
 * 允许跨域的来源。默认空 = 不加 CORS 头：
 * 这个服务只给安卓 App 用，不是浏览器页面，不开放跨域反而更安全
 * （否则任意网页都能拿你的服务器当探针）。真要接网页端再填自己的域名。
 */
const CORS_ORIGIN = process.env.DX_CORS_ORIGIN || ''

/* ---------- 运维：日志 / 备份 / 管理页 / 白名单 / 清理 ---------- */
//
// 这一整段都要在 `loadDb()` **之前**就绪：读坏 data.json 的那条分支（[quarantineCorrupt]）
// 会在模块加载阶段就写日志，那时如果 [log] 里引用的常量还没赋值，就是 TDZ 报错 ——
// 表现是「data.json 一坏服务就起不来」，比原来只丢数据更糟。

/**
 * 读一个数字型环境变量：没设 / 空串 / 不是数字一律退回默认值。
 *
 * 必须单独拿出来挡空串：`Number('') === 0`，而 `''` 在环境变量里是「设了但没写值」的意思
 * （`DX_BACKUP_KEEP=` 这种写法很常见），当成 0 会让「保留份数」变成 1、把备份全删光。
 */
function numEnv(raw, dflt) {
  if (raw === undefined || raw === null || String(raw).trim() === '') return dflt
  const n = Number(raw)
  return Number.isFinite(n) ? n : dflt
}

const DATA_DIR = dirname(DATA_FILE)
/** 图片文件目录：默认 data.json 同目录的 images/；测试用 DX_IMAGES_DIR 可另指 */
const IMAGES_DIR = process.env.DX_IMAGES_DIR || join(DATA_DIR, 'images')
/** 本地时间的三段格式。日志 / 备份文件名都是给人看的，用本地时间比 UTC 好认 */
const ymdOf = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
const hmsOf = (d) => `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}:${String(d.getSeconds()).padStart(2, '0')}`
const stampOf = (d) => `${ymdOf(d).replace(/-/g, '')}-${hmsOf(d).replace(/:/g, '')}`

/**
 * 日志：控制台一行 + 当天的日志文件一行。
 *
 * 为什么要有文件：`Ctrl+C` 关掉的窗口、Docker 里的容器、ssh 断掉的会话，控制台那几行
 * 一关就没了 —— 出问题回头查「昨天晚上谁在反复登录失败」时什么都没有。
 *
 * 三条纪律：
 *  - `DX_LOG=0` 关掉文件，**控制台照打**（测试和临时排查用）；
 *  - 写文件失败**静默退回只打控制台**，绝不在 [log] 里再调一次 [log] 记「日志写不进去」
 *    —— 那是无限递归，真发生时会把事件循环直接烧掉；
 *  - 日志会被截图、贴进工单、打包发给别人，所以调用方**不许**往里塞密码散列、手机号明文、通行证
 *    （现有调用点已经遵守）。
 */
const LOG_ON = process.env.DX_LOG !== '0'
const LOG_DIR = process.env.DX_LOG_DIR || join(DATA_DIR, 'logs')
/** 日志保留天数，0 = 不清理 */
const LOG_KEEP_DAYS = Math.max(0, Math.floor(numEnv(process.env.DX_LOG_KEEP_DAYS, 14)))
let logDirReady = false

function log(...args) {
  console.log(...args)
  if (!LOG_ON) return
  try {
    const now = new Date()
    // 目录按需建一次就够（每次请求都 mkdir 是白花一次系统调用）
    if (!logDirReady) {
      mkdirSync(LOG_DIR, { recursive: true, mode: 0o700 })
      logDirReady = true
    }
    const line = args.map((a) => (typeof a === 'string' ? a : String(a))).join(' ')
    appendFileSync(join(LOG_DIR, `server-${ymdOf(now)}.log`), `[${ymdOf(now)} ${hmsOf(now)}] ${line}\n`, { mode: 0o600 })
  } catch {
    /* 见上：静默退回只打控制台 */
  }
}

/**
 * 数据目录必须**先建出来、并且确认能写**。
 *
 * 为什么非要在启动时做：以前 `mkdirSync` 只给了日志目录和备份目录，`DATA_DIR` 从来没建过。
 * 于是 `DX_DATA=/mnt/usb/data.json`（U 盘没挂上）或路径多打一层目录时，服务**照常启动、
 * 照常对外应答**，手机上显示「已连接」、同步回 `ok:true`，但一个字节都没落盘 ——
 * 控制台上只有一行「每 5 秒重试」，重启之后所有人登记的身份全没了。
 * 这比"起不来"糟得多：用户会以为数据好好的，直到某天重启。
 *
 * 所以口径是：建不出来 / 写不进去 → **拒绝启动**，把原因和路径打成人话。
 * 宁可现在红着脸报错，也不要让人在"看起来一切正常"的假象里丢数据。
 *
 * 第二步的写探测不能省：`mkdir` 成功不代表能写 —— 只读挂载、容器里挂了个只读卷、
 * 磁盘配额满、NAS 上的 ACL 只给了 list，都能「目录建出来了但写文件失败」。
 *
 * 放在 [log] 之后、`loadDb()` 与 `resolveAdminKey()` 之前：前者要能输出原因，
 * 后者会往这个目录里写 `admin-key.txt`（目录不先建好，那儿只会留下一句警告）。
 * `writeDb()` 里**不做**这件事：那是每次写盘都要跑的路径，多一次 mkdir 是白花系统调用。
 */
function ensureDataDir() {
  try {
    mkdirSync(DATA_DIR, { recursive: true })
  } catch (e) {
    const code = (e && (e.code || e.message)) || '未知错误'
    log(`[错误] 数据目录建不出来：${DATA_DIR}（${code}）`)
    log('[错误] 拒绝启动：目录不存在却照常对外服务，手机上会显示「已连接」，但一个字节都写不进去。')
    log('[错误] 请确认盘挂上了、路径没打错、这个目录有写权限，然后再启动。')
    process.exit(1)
  }
  const probe = join(DATA_DIR, '.write-probe')
  try {
    writeFileSync(probe, 'ok', { mode: 0o600 })
  } catch (e) {
    const code = (e && (e.code || e.message)) || '未知错误'
    log(`[错误] 数据目录写不进去：${DATA_DIR}（${code}）`)
    log('[错误] 拒绝启动：同上，服务跑起来也存不下任何东西（只读挂载 / 权限不够 / 配额满都可能是这个）。')
    process.exit(1)
  }
  try {
    unlinkSync(probe)
  } catch {
    /* 删不掉不算错：留下一个 2 字节的 .write-probe 无害，为它拒绝启动才是无理 */
  }
}
ensureDataDir()

/** 删掉过期的日志文件。按**文件名里的日期**算，不看 mtime（复制 / 解压 / 同步盘都会改 mtime） */
function pruneLogFiles() {
  if (!LOG_ON || LOG_KEEP_DAYS <= 0) return
  try {
    if (!existsSync(LOG_DIR)) return
    const cutoff = Date.now() - LOG_KEEP_DAYS * 86_400_000
    for (const f of readdirSync(LOG_DIR)) {
      const m = /^server-(\d{4})-(\d{2})-(\d{2})\.log$/.exec(f)
      if (!m) continue
      const t = new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3])).getTime()
      if (!Number.isFinite(t) || t >= cutoff) continue
      try {
        unlinkSync(join(LOG_DIR, f))
      } catch {
        /* 删不掉（被占用 / 没权限）不影响服务 */
      }
    }
  } catch {
    /* 同上：清理失败不能影响启动 */
  }
}

/**
 * 自动备份。
 *
 * 动机很具体：出过一次「一台机器上的 data.json 被误删 / 被清空，所有人的任务和伙伴
 * 全没了」——写盘再原子也只是「不写坏」，挡不住文件本身消失。这里每隔一段时间把磁盘上那份
 * **复制**一份留档（`copyFileSync`，不是把内存里的 db 序列化再写：内存里可能正处在某个请求
 * 改到一半的状态，而磁盘上那份永远是完整的）。
 *
 * 口径：
 *  - 目录 `DX_BACKUP_DIR`，默认 data.json 同目录下的 `backups/`；
 *  - 距上次备份 ≥ `DX_BACKUP_INTERVAL_H`（默认 6 小时）才备下一份；**0 = 每次写盘都备**；
 *  - 保留 `DX_BACKUP_KEEP`（默认 14）份，按文件名删最旧的；
 *  - 文件名只到秒（`data-YYYYMMDD-HHMMSS.json`）：同一秒内两次写盘会覆盖成一份，这不影响
 *    「有一份完整快照」这个目的（两份都是刚写完的同一状态）；
 *  - **备份失败只打一行日志**，绝不往外抛：它挂在 [writeDb] 的尾巴上，抛出去就等于
 *    「备份出问题 → 存盘失败 → 数据反而丢了」，方向完全反了；
 *  - `DX_BACKUP=0` 关闭。
 */
const BACKUP_ON = process.env.DX_BACKUP !== '0'
const BACKUP_DIR = process.env.DX_BACKUP_DIR || join(DATA_DIR, 'backups')
const BACKUP_INTERVAL_MS = Math.max(0, numEnv(process.env.DX_BACKUP_INTERVAL_H, 6)) * 3_600_000
const BACKUP_KEEP = Math.max(1, Math.floor(numEnv(process.env.DX_BACKUP_KEEP, 14)))
const BACKUP_NAME_RE = /^data-\d{8}-\d{6}\.json$/
/** 上次成功备份的时刻；0 = 还没备过，第一次写盘就会备（启动时若已有 data.json 还会先备一次） */
let lastBackupAt = 0

/** 现有备份文件名，按名字升序 = 从旧到新（名字里就是时间，所以按名字排就是按时间排） */
function backupFiles() {
  if (!BACKUP_ON) return []
  try {
    if (!existsSync(BACKUP_DIR)) return []
    return readdirSync(BACKUP_DIR).filter((f) => BACKUP_NAME_RE.test(f)).sort()
  } catch {
    return []
  }
}

/** 只留最新的 [BACKUP_KEEP] 份，多出来的按文件名从旧到新删 */
function pruneBackups() {
  const list = backupFiles()
  const extra = list.length - BACKUP_KEEP
  if (extra <= 0) return
  for (const f of list.slice(0, extra)) {
    try {
      unlinkSync(join(BACKUP_DIR, f))
    } catch {
      /* 删不掉不影响服务（下一轮还会再来一次） */
    }
  }
}

/** 该备就备一份。成功 true，跳过 / 失败 false。**永远不抛**（见上面的说明） */
function tryAutoBackup(force = false) {
  if (!BACKUP_ON) return false
  // 还没落过盘（或已被移走）：没有东西可备，不当作失败
  if (!existsSync(DATA_FILE)) return false
  const now = Date.now()
  if (!force && now - lastBackupAt < BACKUP_INTERVAL_MS) return false
  try {
    mkdirSync(BACKUP_DIR, { recursive: true, mode: 0o700 })
    const target = join(BACKUP_DIR, `data-${stampOf(new Date(now))}.json`)
    copyFileSync(DATA_FILE, target)
    try {
      chmodSync(target, 0o600)
    } catch {
      /* 权限补不上不影响备份本身（Windows 上本来就常常"成功但什么也没做"） */
    }
    lastBackupAt = now
    pruneBackups()
    return true
  } catch (e) {
    const code = (e && (e.code || e.message)) || '未知错误'
    log(`[备份] 备份失败（${code}），不影响写盘与请求`)
    return false
  }
}

/**
 * 管理口令：`DX_ADMIN_KEY` 环境变量优先；否则 data.json 同目录的 `admin-key.txt`
 * （没有就生成 16 字节随机串写进去，权限 0600）。启动时会打印出来，方便直接点开链接。
 *
 * 放在文件里而不是每次都随机：重启一次口令就变一次的话，用户存的书签第二天就打不开了。
 */
function resolveAdminKey() {
  const fromEnv = String(process.env.DX_ADMIN_KEY || '').trim()
  if (fromEnv) return fromEnv
  const file = join(DATA_DIR, 'admin-key.txt')
  try {
    if (existsSync(file)) {
      const saved = readFileSync(file, 'utf8').trim()
      if (saved) return saved
    }
  } catch {
    /* 读不出来就当没有：下面重新生成一个（这次启动仍然可用） */
  }
  const fresh = randomBytes(16).toString('hex')
  try {
    writeFileSync(file, `${fresh}\n`, { mode: 0o600 })
    try {
      chmodSync(file, 0o600)
    } catch {
      /* 同上 */
    }
  } catch (e) {
    const code = (e && (e.code || e.message)) || '未知错误'
    log(`[警告] 管理口令写不进 ${file}（${code}）：这次启动用的口令只在这个进程里有效`)
  }
  return fresh
}

const ADMIN_KEY = resolveAdminKey()

/* ---------- 公网部署：DX_PUBLIC / DX_PUBLIC_URL ---------- */
//
// 口径先说清楚：**域名、证书、DNS、反向代理 / 隧道，全是部署者自己的事**。
// 这个软件不申请证书、不开 TLS、不碰 DNS —— 它只做三件事：
//  1. 把部署者填进来的对外地址**校验 + 归一化**（填错了当场说清楚，别等他上线之后自己猜）；
//  2. 公网模式下强制几条不能省的底线（口令、https、真实来源 IP），过不了就**不启动**；
//  3. 把它打印成「手机请填：…」，让用户直接抄进 App。
//
// 为什么底线要「不启动」而不是「起来再警告」：公网模式下配错了，症状是**App 一个请求都连不上**，
// 用户在手机上看到的是「未连接服务器」，然后去查 WiFi、重装 App、怀疑手机坏了 ——
// 这个错必须在服务端当场拦住，并且用中文说清楚是哪一项、为什么、怎么改。

/**
 * 解析 `DX_PUBLIC_URL`。**纯函数**：只判断、不打印、不退出（单测靠它）。
 *
 * 规则（部署者填的是他自己的域名，写得随意一点是常态）：
 *  - 前后空白去掉：从 YAML、`.env`、聊天窗口里复制来的值经常带换行和空格；
 *  - **尾部 `/` 全部去掉**：`https://a.com/` 和 `https://a.com` 是同一件事，
 *    留着的话拼管理页链接会变成 `https://a.com//admin`；
 *  - 只认 `http://` / `https://`，且必须解析得出域名：`ftp://x`、`http://`、`abc` 一律非法；
 *  - **端口保留**：`:8443` 这种自建反代很常见，抹掉就等于把用户指到别的服务上；
 *  - 用户名 / 密码（`https://u:p@host`）**丢掉**：那个地址是要打印给别人抄的。
 *
 * 返回 `{ ok, url, why }`。`url === ''` 表示「没设」——空值不算错误（没配域名就是这样）。
 */
function normalizePublicUrl(raw) {
  const src = typeof raw === 'string' ? raw.trim() : ''
  if (!src) return { ok: true, url: '', why: '' }
  // 尾部斜杠可能连着好几个（`https://x.com///`），一起去掉
  const cut = src.replace(/\/+$/, '')
  let u = null
  try {
    u = new URL(cut)
  } catch {
    // `abc`、`http://`（没有域名）都会走到这里
    return { ok: false, url: '', why: 'parse' }
  }
  if (u.protocol !== 'http:' && u.protocol !== 'https:') return { ok: false, url: '', why: 'protocol' }
  if (!u.hostname) return { ok: false, url: '', why: 'host' }
  // 用「协议 + 域名（含端口）+ 路径 + 查询」重新拼：域名统一小写，URL 解析器补上的尾部斜杠丢掉
  const path = u.pathname === '/' ? '' : u.pathname.replace(/\/+$/, '')
  return { ok: true, url: `${u.protocol}//${u.host}${path}${u.search}`, why: '' }
}

/** 把「为什么非法」翻成一句人话（三种：不是网址 / 协议不对 / 没有域名） */
function explainPublicUrl(why) {
  if (why === 'protocol') return '它不以 http:// 或 https:// 开头'
  if (why === 'host') return '它里面没有域名（`http://` 后面就是空的）'
  return '它不是一个能解析出来的网址'
}

/**
 * 非法就打印三行中文错误并 `exit(1)`（文案结构和 [ensureDataDir] 一模一样：
 * 哪里错、为什么、怎么改）。之所以要走 [log] 而不是 `console.log`：
 * 这类问题是**事后要复盘**的（「昨天它为什么自己退了」），日志文件里得有。
 */
function rejectPublicUrl(raw, why) {
  log(`[错误] DX_PUBLIC_URL 填的不是一个能用的对外地址：${String(raw).slice(0, 120)}`)
  log(`[错误] ${explainPublicUrl(why)}。这里只收 http:// 或 https:// 开头、带域名的地址，例如 https://well.example.com`)
  log('[错误] 请改掉 DX_PUBLIC_URL 再启动；不用域名就把这一项删掉（留空 = 不设）。')
  process.exit(1)
}

/** 公网模式：`DX_PUBLIC=1`，或启动时交互输入了域名（见 [askPublicUrl]） */
let PUBLIC_MODE = process.env.DX_PUBLIC === '1'
/** 归一化后的对外地址；`''` = 没设（那就只打印本机地址，由部署者自己拼域名） */
let PUBLIC_URL = ''

// 环境变量里填了就先过一遍：非法就地退出，别等到打印那一行时才发现
if (String(process.env.DX_PUBLIC_URL || '').trim()) {
  const parsed = normalizePublicUrl(process.env.DX_PUBLIC_URL)
  if (!parsed.ok) rejectPublicUrl(process.env.DX_PUBLIC_URL, parsed.why)
  PUBLIC_URL = parsed.url
  // 只填地址、不声明 DX_PUBLIC：允许。有人只是想让打印出来的地址好抄一点，
  // 并不打算上公网 —— 那就不该被「必须 https + 必须有口令」这套闸门拦住。
}

/**
 * 公网模式的三条强制闸门。放在 `server.listen` 之前调用。
 *
 * 为什么是这三条，而不是十条：
 *  - **口令**：不设 `DX_ADMIN_KEY` 时口令会自动生成到数据目录的 `admin-key.txt`。
 *    自己在本机先跑一下时这很贴心；对外部署时这就是**口令和钥匙放在同一个抽屉里** —— 备份、同步盘、
 *    容器卷、误发给别人的压缩包，任何一样被人拿到，管理页就一起送出去了。
 *  - **https**：App 侧 `Net.kt:307` 对「http + 域名 / 公网 IP」是**直接拒绝**的。
 *    所以填 http 的域名不是「不安全但能用」，而是**根本连不上**，且服务端一点痕迹都没有
 *    （请求根本没到）。这种错最难查，必须在启动时就拦。
 *    **没填 `DX_PUBLIC_URL` 也拦**：公网模式下地址是必须交代清楚的一项，
 *    漏填时服务照旧绑 0.0.0.0 起起来，等于三条闸门只剩一条在起作用。
 *  - **真实来源 IP**：反代后面所有人的 remoteAddress 都是 127.0.0.1，
 *    不限流按转发头算的话，一个人刷满额度 = 所有人一起 429。
 *
 * 白名单为空**不阻断**：它只影响「谁能登记」，不影响「已经登记的人能不能用」，
 * 而且有人就是想要一台对朋友开放的服务器。只在启动打印里给一行警告（见 [onListening]）。
 */
function enforcePublicMode() {
  if (!PUBLIC_MODE) return
  // 闸门 1：必须**显式**设口令。看的是环境变量，不是 ADMIN_KEY —— 后者可能来自自动生成的文件。
  //
  // **报错必须给出「两条并列的改法」**（引导断裂）：这套东西的主路径之一是
  // **双击 `启动服务器.cmd`**，而那些用户照做一条 `DX_ADMIN_KEY=$(openssl rand -hex 16)`
  // 是做不到的 —— 那是 bash 语法，Windows 的 cmd 里不认，而且没人告诉他「在哪儿设」。
  // 结果就变成：问他域名 → 他填了 → 立刻拒绝启动 → 给的补救他做不了。
  // 现在 Windows 那条指到**具体文件、具体那一行**（那个文件里真的有一段「可选配置」）。
  if (!String(process.env.DX_ADMIN_KEY || '').trim()) {
    log('[错误] 公网模式（DX_PUBLIC=1）但没有设 DX_ADMIN_KEY。')
    log(`[错误] 不设的话，口令会被自动生成到数据目录的 admin-key.txt（${join(DATA_DIR, 'admin-key.txt')}）——`)
    log('       那等于把口令和钥匙放在同一个抽屉里：谁拿到数据目录（备份 / 同步盘 / 容器卷 / 打包发人的压缩包）就等于拿到了管理页。')
    log('[错误] 怎么改（口令和域名写在同一处，下次启动就不会再问）：')
    log('       · Linux / Docker：启动前设环境变量，例如 DX_ADMIN_KEY=<你的长口令> node server.mjs；')
    log('         用 openssl 现生成也行：DX_ADMIN_KEY=$(openssl rand -hex 16) node server.mjs；')
    log('         compose 就写进 environment: 的 DX_ADMIN_KEY: "<你的长口令>"。')
    log('       · Windows 双击启动：用记事本打开同目录的「启动服务器.cmd」，找到里面「===== 可选配置 =====」那一段，')
    log('         把 set "DX_ADMIN_KEY=..." 这一行前面的 rem 删掉、填上口令，保存后重新双击；')
    log('         或者在新开的命令行窗口里执行 setx DX_ADMIN_KEY "你的长口令"，然后【重开一个窗口】再双击')
    log('         （setx 只对之后启动的程序生效，已经开着的窗口看不到新值）。')
    log('       口令不需要是随机串，30 个字符以上的任意一串就够；关键是别用 123456、别和 data.json 一起打包发人。')
    process.exit(1)
  }
  // 闸门 2：公网模式必须**显式**给一个 https 的对外地址。
  // 以前只在填了 http:// 的时候拦 —— 漏设 DX_PUBLIC_URL 这一档会被放行，服务照旧绑
  // 0.0.0.0 起起来，只在日志里打两行提示；那等于公网模式下什么闸门都没生效。
  if (!PUBLIC_URL) {
    log('[错误] 公网模式（DX_PUBLIC=1）但没有设 DX_PUBLIC_URL：软件不知道你的对外地址，')
    log('       没法确认请求是从哪层反向代理转进来的，只能按「明文 8787 可能直接露在外面」处理，所以不启动。')
    log('[错误] 请同时设 DX_PUBLIC_URL=https://你的域名（App 只认 https；填 http 也连不上）。')
    log('[错误] 怎么改：')
    log('       · Linux / Docker：DX_PUBLIC=1 DX_PUBLIC_URL=https://你的域名 DX_ADMIN_KEY=<长口令> node server.mjs')
    log('         （compose 就写进同目录 .env 或 environment: 里，三项一起给）；')
    log('       · Windows 双击：打开同目录「启动服务器.cmd」，找到「===== 可选配置 =====」那一段，')
    log('         把 set "DX_PUBLIC_URL=https://..." 那一行前面的 rem 删掉、填上你的域名，保存后重新双击；')
    log('       · 只是想在这台机器上验证、或在反向代理后面转发：把 DX_PUBLIC 去掉，')
    log('         改设 DX_HOST=127.0.0.1（+ DX_TRUST_PROXY=1），见 README 第 6 章。')
    process.exit(1)
  }
  if (PUBLIC_URL.startsWith('http://')) {
    log(`[错误] 公网模式（DX_PUBLIC=1）但 DX_PUBLIC_URL 是 http:// 开头：${PUBLIC_URL}`)
    log('[错误] App 对「http + 域名 / 公网 IP」是直接拒绝的（客户端 Net.kt:307）——填 http 的域名根本连不上，')
    log('       用户只会以为服务器坏了，而且这个错在服务端没有任何痕迹（请求根本没发出来）。')
    log('[错误] 请改成 https://…（证书由你的反向代理 / 隧道申请，公网必须用真证书；自签证书 App 不认）。')
    process.exit(1)
  }
  // 闸门 3：公网等价 DX_TRUST_PROXY=1
  TRUST_PROXY = true
}


/**
 * 身份白名单：`DX_ALLOW_CODES=CODE1,CODE2`（逗号分隔，大小写随意）。
 *
 * **不设 / 空 = 不限制**，行为和现在完全一致 —— 这是给「自己家 / 小团队那台服务器」用的开关：
 * 把服务器放到能被人扫到的地方（公网、公司网）时，至少不让陌生人登记进来。
 *
 * 口径：**名单外一律不受理** —— 新登记拒、登录拒、已经登录的通行证也立刻失效。
 *
 * 四处判（都只是这一句 `codeAllowed(...)`，文案统一用 [ALLOW_ONLY_MSG] / [ALLOW_NEW_MSG]，不新造）：
 *  1. [auth]：拿到通行证对应的人之后 —— 聊天 / 鼓励 / 伙伴 / 反馈 / 清空 / 注销 / poll 这些
 *     「要通行证」的接口，名单外的人一律不受理；
 *  2. `sync` 的**新登记**分支 —— 必须在 `upsertUser` 之前，判不过就一个字节都没写；
 *  3. `sync` 的**已登录**分支 —— 紧跟在「是不是同一个身份」之后。少了这一句，把一个身份从
 *     名单里删掉之后，他那台手机的旧通行证还能照常同步到过期（30 天），等于"没踢掉"；
 *  4. `login` 查到人之后、比对密码之前 —— 否则「密码对不对」和「开不开放」两件事会混在一起。
 *
 * 顺序在每一处都有讲究：能说的先说（这台设备是不是这个身份 / 这个码存不存在），
 * 再说不开放 —— 否则「服务器不收这个人」会被误读成「密码错了」。
 */
const ALLOW_CODES = new Set(
  String(process.env.DX_ALLOW_CODES || '')
    .split(',')
    .map((s) => s.trim().toUpperCase())
    .filter(Boolean),
)
const ALLOW_ONLY_MSG = '这台服务器只对指定身份开放'
const ALLOW_NEW_MSG = '这台服务器没有开放新登记，需要管理员先把身份码加入白名单'
/** 名单为空 = 放行（[str] 在运行期才用到，这里是箭头函数，不影响加载顺序） */
const codeAllowed = (code) => !ALLOW_CODES.size || ALLOW_CODES.has(str(code, 8).toUpperCase())

/**
 * 聊天 / 通知按天清理：`DX_CHAT_KEEP_DAYS` 默认 90 天，`0` = 不清理。
 *
 * **只动 `db.chats` / `db.messages` 这两张全局表，`users` 一个字不动**：
 * 任务和打卡是用户自己的记录（那一份的权威在手机上），服务器无权替他删。
 */
const CHAT_KEEP_DAYS = Math.max(0, Math.floor(numEnv(process.env.DX_CHAT_KEEP_DAYS, 90)))

/**
 * 清理（聊天 / 通知 + 过期日志）跑一次的间隔。
 *
 * 以前只有「启动时」清一次日志，而常驻不重启的机器几个月都不重启 —— `logs/` 会一直涨，
 * 而文档告诉用户「留 14 天」。现在聊天清理和日志清理挂同一个定时器，跑同一个间隔。
 *
 * `DX_PRUNE_INTERVAL_H` 只在测试里用（自检要把它设成 0.0002 小时 = 0.72 秒才能验）。
 * **`<= 0` / 非法值一律按 24 小时算**：`setInterval(0)` 不是「不跑」，而是"每一轮事件循环都跑一遍"，
 * 那会把进程 CPU 钉死 —— 一个只该每 24 小时跑一次的维护任务绝不该有这种退化分支。
 */
const PRUNE_INTERVAL_H = numEnv(process.env.DX_PRUNE_INTERVAL_H, 24)
const PRUNE_INTERVAL_MS = (PRUNE_INTERVAL_H > 0 ? PRUNE_INTERVAL_H : 24) * 3_600_000

/** 跑一次清理。确有删除才写盘 + 记一行日志（没删就不写盘，省一次 IO） */
function pruneOldChats() {
  if (!(CHAT_KEEP_DAYS > 0)) return
  const cutoff = Date.now() - CHAT_KEEP_DAYS * 86_400_000
  // 时间读不出来的一律**留着**：宁可多留一条，也不因为一个畸形字段把用户的聊天删掉
  const tooOld = (x) => {
    const t = Date.parse(x && x.at)
    return Number.isFinite(t) && t < cutoff
  }
  const chatsBefore = (db.chats || []).length
  const messagesBefore = (db.messages || []).length
  db.chats = (db.chats || []).filter((c) => !tooOld(c))
  db.messages = (db.messages || []).filter((m) => !tooOld(m))
  const droppedChats = chatsBefore - db.chats.length
  const droppedMessages = messagesBefore - db.messages.length
  if (!droppedChats && !droppedMessages) return
  save()
  log(`[清理] 清理了 ${droppedChats} 条聊天、${droppedMessages} 条通知（只保留最近 ${CHAT_KEEP_DAYS} 天）`)
}

/* ---------- 图片 ---------- */

const imageFile = (id) => join(IMAGES_DIR, `${id}.jpg`)

function ensureImagesDir() {
  if (!existsSync(IMAGES_DIR)) mkdirSync(IMAGES_DIR, { recursive: true, mode: 0o700 })
}

/** 删文件，删不掉也不算错（记录已经先删了；孤文件留着不影响功能） */
function unlinkImageFile(id) {
  try {
    unlinkSync(imageFile(id))
  } catch {
    /* 文件本来就不在 / 没权限：不影响索引清理 */
  }
}

/** 某个编号的图片是不是这个人的这一种用途；是就删索引 + 删文件，返回 true */
function dropOwnedImage(id, ownerId, kind = '') {
  const key = str(id, 64)
  if (!key || !db.images || !Object.prototype.hasOwnProperty.call(db.images, key)) return false
  const rec = db.images[key]
  if (!rec || rec.owner !== ownerId) return false
  if (kind && rec.kind !== kind) return false
  delete db.images[key]
  unlinkImageFile(key)
  return true
}

/** 这个账号名下所有图片编号（注销时先收集，写盘成功了才删文件） */
function ownedImageIds(ownerId) {
  return Object.entries(db.images || {})
    .filter(([, r]) => r && r.owner === ownerId)
    .map(([k]) => k)
}

/** 任务图片归属日期的键（yyyy-MM-dd）。单独写一个常量，loadDb 时也能用 */
const IMAGE_DAY_RE = /^\d{4}-\d{2}-\d{2}$/
/** 旧库迁移：loadDb 里迁过就置 true，等 save() 可用后补写一次盘 */
let imagesMigratedOnLoad = false

/**
 * 清理过期的任务图片：只动 kind === 'task' 且超过 TTL 的，头像不自动过期。
 * 删索引、删文件，并把所有任务 `dayImages` 里对它的引用摘掉
 * （否则伙伴拿到的任务里还带着一个已经取不到的编号；摘空的日期键一起去掉）。
 * 时间读不出来的**留着**（同聊天清理口径：宁可多留一张，不因一个畸形字段删用户的东西）。
 */
function pruneImages(now = Date.now()) {
  if (!db.images) db.images = {}
  const gone = []
  for (const [id, rec] of Object.entries(db.images)) {
    if (!rec || rec.kind !== 'task') continue
    const t = Date.parse(rec.at)
    if (!Number.isFinite(t) || t + TASK_IMAGE_TTL_MS > now) continue
    gone.push(id)
  }
  if (!gone.length) return 0
  const set = new Set(gone)
  for (const id of gone) {
    delete db.images[id]
    unlinkImageFile(id)
  }
  for (const u of Object.values(db.users)) {
    if (!Array.isArray(u.tasks)) continue
    for (const t of u.tasks) {
      const map = t && t.dayImages
      if (!map || typeof map !== 'object' || Array.isArray(map)) continue
      for (const day of Object.keys(map)) {
        const ids = map[day]
        if (!Array.isArray(ids) || !ids.some((x) => set.has(x))) continue
        const rest = ids.filter((x) => !set.has(x))
        if (rest.length) map[day] = rest
        else delete map[day]
      }
    }
  }
  save()
  log(`[清理] 清理了 ${gone.length} 张过期任务图片（服务器只保留最近 ${Math.round(TASK_IMAGE_TTL_MS / 3_600_000)} 小时）`)
  return gone.length
}

/** 任务里的 images 收成「合法编号 + 去重 + 最多 MAX_TASK_IMAGES 个」；不是数组就当没有 */
function cleanTaskImages(raw) {
  if (!Array.isArray(raw)) return []
  const out = []
  for (const v of raw) {
    // 这里不用 str()：loadDb 迁移旧库时就要调用，而 str 是后面才初始化的 const（TDZ）
    const id = typeof v === 'string' ? v.slice(0, 64) : ''
    if (!IMAGE_ID_RE.test(id) || out.includes(id)) continue
    out.push(id)
    if (out.length >= MAX_TASK_IMAGES) break
  }
  return out
}

/**
 * 任务里的「按天图片」收成「合法日期 → 合法编号（去重、每天最多 MAX_TASK_IMAGES 个）」，
 * 日期按升序排好（比较结果稳定）。不是对象 / 坏日期 / 空组都丢掉。
 */
function cleanDayImages(raw) {
  const out = {}
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return out
  for (const day of Object.keys(raw).sort()) {
    if (!IMAGE_DAY_RE.test(day)) continue
    const ids = cleanTaskImages(raw[day])
    if (ids.length) out[day] = ids
  }
  return out
}

/**
 * 收一条客户端报上来的任务：
 * - 带 `dayImages` 的按新格式收；
 * - 老客户端只带平铺 `images`：按这次同步的「今天」归到当天
 *   （老客户端没有按天的概念，图就是当天传的）；
 * - 落库只存 `dayImages`，不保留旧 `images`（以后新老客户端都从 `dayImages` 取）。
 */
function taskForStore(t, today) {
  const src = t && typeof t === 'object' ? t : {}
  let dayImages = cleanDayImages(src.dayImages)
  if (!('dayImages' in src) && Array.isArray(src.images)) {
    const ids = cleanTaskImages(src.images)
    dayImages = ids.length && IMAGE_DAY_RE.test(String(today || '')) ? { [today]: ids } : {}
  }
  const out = { ...src, dayImages }
  delete out.images
  return out
}

/**
 * 升级前旧库里任务只挂平铺 `images`：按图片索引里的上传时间 `rec.at`
 * 归到当天；索引里没有 / 时间读不出来归迁移当天。下次存盘写的就是 `dayImages`。
 */
function migrateLegacyTaskImages() {
  let changed = false
  for (const u of Object.values(db.users || {})) {
    if (!u || !Array.isArray(u.tasks)) continue
    for (const t of u.tasks) {
      if (!t || typeof t !== 'object') continue
      if (t.dayImages && typeof t.dayImages === 'object' && !Array.isArray(t.dayImages)) {
        if ('images' in t) {
          delete t.images
          changed = true
        }
        continue
      }
      if (!Array.isArray(t.images)) continue
      const raw = {}
      for (const id of cleanTaskImages(t.images)) {
        const rec = db.images && db.images[id]
        const at = rec ? Date.parse(rec.at) : NaN
        const day = Number.isFinite(at) ? ymdOf(new Date(at)) : ymdOf(new Date())
        const list = raw[day] || (raw[day] = [])
        if (list.length < MAX_TASK_IMAGES && !list.includes(id)) list.push(id)
      }
      t.dayImages = cleanDayImages(raw)
      delete t.images
      changed = true
    }
  }
  return changed
}

/* ---------- 数据 ---------- */

const emptyDb = () => ({ users: {}, messages: [], chats: [], requests: [], feedback: [], images: {} })

let db = emptyDb()

/**
 * 把读不出来的 data.json 改名留档，然后按空库启动。
 *
 * 以前这里只 catch 打一行日志、文件原样不动，看着像"很安全"，其实最危险的正是那个文件：
 * 之后任何一个请求都会触发 save()，150 毫秒后 `renameSync` 用空库原子地把原文件整个换掉
 * ——全量数据永久消失，日志里还写着「原文件没动」。改名留档之后，最坏情况是
 * 「这一次从空库开始」，原文件始终还在，能捞多少捞多少。
 *
 * 连改名都失败（目录只读、文件被独占锁住）就**拒绝启动**：带着一个还能救的文件启动，
 * 等于替用户签字同意覆盖它。
 */
function quarantineCorrupt(why) {
  const keep = `${DATA_FILE}.corrupt-${Date.now()}`
  try {
    renameSync(DATA_FILE, keep)
  } catch (e) {
    const code = (e && (e.code || e.message)) || '未知错误'
    log(`[错误] data.json 读不出来（${why}），改名留档也失败了（${code}）。`)
    log('[错误] 拒绝启动：现在启动的话，接下来第一次存盘就会用空数据覆盖掉这个文件。')
    log(`[错误] 请先手动把这个文件备份走再重启。路径：${DATA_FILE}`)
    process.exit(1)
  }
  log(`[警告] data.json 读不出来（${why}）。原文件已改名留档为 ${keep}，本次从空数据开始。`)
  log('[警告] 那个文件里可能还有能捞回来的内容，需要时用编辑器打开看看再决定。')
}

/** 读 data.json。读坏了走 [quarantineCorrupt]，绝不留在原地等被覆盖。 */
function loadDb() {
  if (!existsSync(DATA_FILE)) return
  let parsed = null
  try {
    parsed = JSON.parse(readFileSync(DATA_FILE, 'utf8'))
  } catch (e) {
    quarantineCorrupt((e && (e.code || e.message)) || '解析失败')
    return
  }
  // `typeof [] === 'object'`、`![]` 也是假，所以数组必须单独挡一次：
  // 内容为 `[]` 时原来不进隔离分支，原文件留在原地，150 毫秒后就被空库覆盖 —— 和「静默覆盖」
  // 是同一个坑，只是入口换成了数组。
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    // 空文件、一个数字、一个数组：都不是这个服务器的库格式，同样不能留在原地被覆盖
    quarantineCorrupt('内容不是一个 JSON 对象')
    return
  }
  db = {
    users: parsed.users && typeof parsed.users === 'object' ? parsed.users : {},
    messages: Array.isArray(parsed.messages) ? parsed.messages : [],
    chats: Array.isArray(parsed.chats) ? parsed.chats : [],
    requests: Array.isArray(parsed.requests) ? parsed.requests : [],
    // 漏了这一项，重启后第一次存盘就会把收到的反馈全抹掉
    feedback: Array.isArray(parsed.feedback) ? parsed.feedback : [],
    // 图片索引：老库没有这一项 → 空对象；索引是 id → { owner, kind, at, size }
    images:
      parsed.images && typeof parsed.images === 'object' && !Array.isArray(parsed.images)
        ? parsed.images
        : {},
  }
  // 旧库任务只有平铺 images→ 迁成按天 dayImages
  if (migrateLegacyTaskImages()) imagesMigratedOnLoad = true
}

loadDb()

/**
 * 启动时先备一份：**在任何人能发出请求之前**就把当前这份留个底。
 *
 * 这一步覆盖的是最典型的事故剧本 ——「升级服务 / 改配置 / 手动编辑 data.json，然后发现弄坏了」。
 * 只要那次启动成功了，`backups/` 里就有一份启动前的快照，不用等 6 小时后的第一次定时备份。
 * 已有 data.json 才备（第一次启动没有文件可备）；失败只记一行日志，不影响启动。
 */
tryAutoBackup(true)

let saveTimer = null
/** 上次写盘是不是失败了（只用来决定「恢复」日志打一次，不重复刷屏） */
let saveFailed = false
const SAVE_RETRY_MS = 5_000
// 旧库的图片格式刚迁完（loadDb 里标记的）：落一次盘，下次启动不用再迁
if (imagesMigratedOnLoad) save()

/**
 * 正在收尾退出。防两个信号前后脚到达时重复收尾：
 * 第二次 `flushNow()` + `exit` 会在第一次写完盘、还没退干净的窗口里插进来。
 */
let shuttingDown = false

/**
 * 过期日志清一次 + 聊天清理跑第一次，之后按 `DX_PRUNE_INTERVAL_H`（默认 24 小时）再跑。
 *
 * 放在这个位置而不是更早：`pruneOldChats` 里会调 [save]，而 save 用的 `saveTimer`
 * 是上面那个 `let` —— 在它初始化之前调用就是 TDZ 报错。这里既在初始化之后，
 * 又仍然早于 `server.listen`，所以「启动时清一次」是真的在接客之前清完。
 *
 * **两样一起清**：原来只给 `pruneOldChats` 挂了定时器，日志清理只在启动时跑一次，
 * 常驻不重启的机器 `logs/` 会无限增长 —— 而文档写的是「留 14 天」。
 *
 * 定时器 `.unref()`：自检脚本和「手工 node server.mjs 跑一下看看」都靠它正常退出。
 */
pruneLogFiles()
pruneOldChats()
pruneImages()
const cleaner = setInterval(() => {
  pruneOldChats()
  pruneImages()
  pruneLogFiles()
}, PRUNE_INTERVAL_MS)
if (typeof cleaner.unref === 'function') cleaner.unref()

/**
 * 真正落盘：先写临时文件再改名，断电也不会留下写了一半的文件。
 * 失败会抛（给 [flushNow] 判断），成功返回 true。
 *
 * 权限 **0600**：里面是明文的任务、聊天、扣分记录和密码散列，
 * 默认让同机器上的其他账号也能读没必要。
 * Windows 上 chmod 只动只读位，rename 之后也可能丢掉继承来的权限，
 * 所以改名后再补一次——补不上不算错（那里本来就常常"成功但什么也没做"）。
 *
 * **Windows 上这一层等于没有**（文档，代码不改）：`mode: 0o600` 和 `chmodSync`
 * 在 NTFS 上都只影响只读位，同机器的其他本地账号仍然能直接打开 data.json 读到全部明文。
 * 需要真隔离就把它放在单独的 Windows 用户下跑，或者用 BitLocker / 单独的数据盘权限策略。
 * 故意不去调 `icacls`：那会在别人的机器上改 ACL，出问题时比"没隔离"更难收拾。
 */
function writeDb() {
  const tmp = `${DATA_FILE}.tmp`
  writeFileSync(tmp, JSON.stringify(db), { mode: 0o600 })
  renameSync(tmp, DATA_FILE)
  try {
    chmodSync(DATA_FILE, 0o600)
  } catch {
    /* 改不了权限不影响数据本身，不当作写盘失败 */
  }
  /**
   * 写成功了才备份：备份的是**磁盘上那份**（见 [tryAutoBackup] 里的 copyFileSync），
   * 所以磁盘上一定是一份完整的库才可能被复制走。挂在 return 之前而不是之后，
   * 是因为这里一旦提前 return，备份就永远等不到下一次写盘。
   * `tryAutoBackup` 自己吞掉所有异常 —— 备份失败不能变成"写盘失败"。
   */
  tryAutoBackup()
  return true
}

/**
 * 攒 150 毫秒一起写。
 *
 * **写盘异常绝对不能往外抛**：这个回调跑在定时器里，抛出去就是未捕获异常，
 * Node 会直接结束进程——磁盘满、杀软锁文件、目录没权限，都会让所有人的同步一起断。
 * 所以这里只记日志 + 5 秒后重试，进程继续跑。
 */
function save() {
  if (saveTimer) return
  saveTimer = setTimeout(attemptSave, 150)
}

/** 一次写盘尝试。进来先把自己从「待执行」里摘掉，失败才重新排一次。 */
function attemptSave() {
  saveTimer = null
  try {
    writeDb()
    if (saveFailed) {
      saveFailed = false
      log('[恢复] data.json 写盘恢复正常')
    }
  } catch (e) {
    const code = (e && (e.code || e.message)) || '未知错误'
    if (!saveFailed) {
      saveFailed = true
      log(`[错误] data.json 写盘失败（${code}）。内存里的改动还在，每 5 秒重试一次。`)
    }
    if (!saveTimer) saveTimer = setTimeout(attemptSave, SAVE_RETRY_MS)
  }
}

/**
 * 立刻写盘并告诉调用方成不成。给「删了就不该回来」的操作（注销）用：
 * 写不下去就回失败，别让用户以为删掉了、重启又冒出来。
 */
function flushNow() {
  try {
    writeDb()
    saveFailed = false
    return true
  } catch (e) {
    const code = (e && (e.code || e.message)) || '未知错误'
    saveFailed = true
    log(`[错误] 立即写盘失败（${code}）`)
    return false
  }
}

/**
 * 最后一道兜底：真出了没接住的异常，记一笔继续服务，别让一个人把所有人的服务器弄停。
 *
 * 但不能无限兜：异常要是发生在 `db` 改到一半（比如某次循环里改了 user 的一半字段），
 * 内存就已经是不可信状态了，而后台的 attemptSave 会隔 5 秒把这份坏内存写进 data.json，
 * 等于用「不崩」换「静默写坏」。
 *
 * 所以口径是：短时间连续出错说明不是偶发，退出让外面的守护（或人）重启，
 * 重启后从磁盘上的最后一份好数据继续——比带着坏内存硬撑安全。
 */
const CRASH_WINDOW_MS = 60_000
const CRASH_MAX = 10
const crashTimes = []
process.on('uncaughtException', (e) => {
  log(`[错误] 未捕获异常：${(e && e.stack) || e}`)
  const now = Date.now()
  crashTimes.push(now)
  while (crashTimes.length && now - crashTimes[0] > CRASH_WINDOW_MS) crashTimes.shift()
  if (crashTimes.length >= CRASH_MAX) {
    log(`[错误] ${CRASH_WINDOW_MS / 1000} 秒内连出 ${crashTimes.length} 次未捕获异常，内存状态不可信，退出。请重启服务。`)
    process.exit(1)
  }
})

/* ---------- 小工具 ---------- */

const str = (v, max = 200) => (typeof v === 'string' ? v.slice(0, max) : '')
/**
 * 按**码点**截断，不是按 UTF-16 单元。
 *
 * `slice` 数的是 UTF-16 单元，emoji 占两个。客户端按码点放行 200 字，
 * 服务端要是按单元切 200，一条 150 个 emoji 的聊天会被砍成 100 个，
 * 而且截断点落在代理对中间时末位是孤立代理（`U+D83D`），接收端显示成方块。
 * 凡是「用户能输入的长文本」都走这里，别用 str。
 */
const clip = (v, max) => (typeof v === 'string' ? [...v].slice(0, max).join('') : '')
/**
 * FNV-1a 64 位，16 位小写十六进制 —— 和客户端 `SyncHash.fnv1a` 是同一套算法。
 *
 * 用来给手机号做「能比较、但反推不回去」的指纹：同步回复里只回指纹，
 * 不回明文。客户端本来就有原文，它只需要知道「服务器那份和我的
 * 是不是同一个」，不需要服务器再念一遍。
 */
const fnv1a = (text) => {
  const MASK = (1n << 64n) - 1n
  let h = 0xcbf29ce484222325n
  for (const b of Buffer.from(String(text), 'utf8')) {
    h = (h ^ BigInt(b)) & MASK
    h = (h * 0x100000001b3n) & MASK
  }
  return h.toString(16).padStart(16, '0')
}
/** 日志里不留完整的身份码 / 昵称：只留前几位，够自己对上是谁就行 */
const mask = (v, keep = 2) => {
  const s = str(v, 64)
  if (!s) return ''
  return s.slice(0, Math.min(keep, s.length)) + '*'.repeat(Math.max(0, Math.min(6, s.length - keep)))
}
const hmOf = (d) => `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
const dayStr = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
const DAY_RE = /^\d{4}-\d{2}-\d{2}$/
const HM_RE = /^\d{2}:\d{2}$/
/** 某个时间点在"偏移 tz 分钟的时区"里的日期 */
const dateIn = (t, tz) => new Date(t + tz * 60000).toISOString().slice(0, 10)
/** ISO 时间 → 指定时区里的 HH:mm；坏数据返回空串 */
const hmIn = (iso, tz) => {
  const t = Date.parse(iso)
  return Number.isNaN(t) ? '' : new Date(t + tz * 60000).toISOString().slice(11, 16)
}
const toMinutes = (hhmm) => {
  const [h, m] = String(hhmm).split(':').map(Number)
  return h * 60 + m
}
const stamp = () => hmOf(new Date())
const nowIso = () => new Date().toISOString()

/**
 * 请求方报上来的"钟"：today（YYYY-MM-DD）、now（HH:mm）、tz（比 UTC 快多少分钟，北京 = 480）。
 * 缺了或格式不对就退回服务器自己的时钟和时区（老版本 App、自检脚本）。
 *
 * **只用于请求方自己的账号**（自己报的今天决定自己这份数据的归属）。
 * 看伙伴（partnerView / 伙伴取图）一律不用它，改用服务器时钟 + 对方登记的时区（见 [partnerClockOf]）。
 */
function clockOf(body) {
  const d = new Date()
  const tzNum = Number(body.tz)
  const tz = Number.isInteger(tzNum) && Math.abs(tzNum) <= 840 ? tzNum : -d.getTimezoneOffset()
  const today = DAY_RE.test(String(body.today || '')) ? String(body.today) : dayStr(d)
  const nowMin = HM_RE.test(String(body.now || '')) ? toMinutes(body.now) : toMinutes(hmOf(d))
  return { today, nowMin, tz }
}

/**
 * 一个账号自己登记的时区（分钟，北京 = 480）；没登记过 / 坏值 → null。
 * `/api/sync` 每次把客户端报的 `tz`（clockOf 已限制在 ±840）记到 `user.tz` 上。
 */
function tzOfUser(u) {
  const tz = Number(u && u.tz)
  return Number.isInteger(tz) && Math.abs(tz) <= 840 ? tz : null
}

/**
 * 「对方那边的今天 / 现在几点」= **服务器时钟 + 对方登记的时区**。
 *
 * 以前伙伴视图直接拿看的人（请求方）报上来的 today / now / tz 算对方今天：
 * 把 today 报成昨天，就能在伙伴视图和 /api/imageGet 里拿到对方往天的任务图和按昨天口径
 * 重算的「今日任务」—— 和「往天的图彻底取不到」的承诺相反。现在请求里的钟只用于自己的账号，
 * 看伙伴一律按服务器时间 + 对方 sync 时登记的时区算；对方还没登记过时区（老库里的账号
 * 还没同步过一次）就退回服务器本地时区，**也不信请求方报的时区**。
 */
function partnerClockOf(owner) {
  const d = new Date()
  const tz = tzOfUser(owner)
  const t = tz === null ? -d.getTimezoneOffset() : tz
  const iso = d.toISOString()
  return { tz: t, today: dateIn(d.getTime(), t), nowMin: toMinutes(hmIn(iso, t)), nowMs: d.getTime() }
}

/** 请求体里的数组字段：不是数组就当空的，元素不是对象也丢掉 */
const arr = (v) => (Array.isArray(v) ? v.filter((x) => x && typeof x === 'object') : [])

/** 带标记的错误：处理器会把标记原样带回给 App */
const fail = (msg, flags = {}) => Object.assign(new Error(msg), flags)

/* ---------- 通行证 / 密码 ---------- */

/**
 * 签发通行证。**一个账号永远只留最新的一张**（单设备登录，这是有意的设计）：
 * 在另一台手机上登录，原来那张立刻作废——那台手机的同步会收到 auth 失败 + kicked，
 * 界面上弹「这个账号在另一台手机上登录了」。
 * 不做成多张并存，是因为两台手机同时在线会互相覆盖数据（谁最后同步谁赢），
 * 比"后登录的把前一个挤下去"更难解释。
 */
const issueToken = (u) => {
  const t = randomBytes(24).toString('hex')
  const now = Date.now()
  u.tokens = [{ t, at: now, exp: now + TOKEN_TTL_MS }]
  // 顺手记进索引（见 userByToken）。旧那张留在索引里也无妨：
  // 命中时会因为 `u.tokens` 里已经找不到它而删掉。
  tokenIndex.set(t, u.id)
  return t
}

/**
 * 通行证索引：token → 身份编号。
 *
 * 以前 userByToken 每个请求都要遍历全部用户，人一多，每个请求都在做一次 O(用户数) 的扫表。
 * **命中后仍然要回查 `u.tokens`**：索引只是一份缓存，真正的数据在用户对象上
 * （另一台手机登录会整份换掉 tokens，注销会删掉用户，索引都可能滞后）。
 * 未命中时退回全表扫描并把结果补进索引，所以索引为空也不会认不出人。
 * 过期语义保持原样：找到但已过期 → 直接不认，不继续往下扫。
 */
const tokenIndex = new Map()

/** 按当前 db 重建索引。启动时、以及整份换掉 db 之后各调一次。 */
function rebuildTokenIndex() {
  tokenIndex.clear()
  for (const u of Object.values(db.users)) {
    for (const tk of u.tokens || []) {
      if (tk && typeof tk.t === 'string' && tk.t) tokenIndex.set(tk.t, u.id)
    }
  }
}

/** 按通行证找人；没有 / 过期 / 找不到都返回 null。找到就顺手续期 */
function userByToken(token) {
  const t = str(token, 128)
  if (!t) return null
  const now = Date.now()
  const fromIndex = tokenIndex.get(t)
  if (fromIndex !== undefined) {
    const u = userById(fromIndex)
    const hit = u ? (u.tokens || []).find((x) => x.t === t) : null
    if (hit) {
      if (hit.exp <= now) return null
      hit.exp = now + TOKEN_TTL_MS
      return u
    }
    // 索引指向的那条已经不在了（被顶下线 / 这个账号注销了）：删掉它，别让索引一直长
    tokenIndex.delete(t)
  }
  for (const u of Object.values(db.users)) {
    const hit = (u.tokens || []).find((x) => x.t === t)
    if (!hit) continue
    if (hit.exp <= now) return null
    hit.exp = now + TOKEN_TTL_MS
    tokenIndex.set(t, u.id)
    return u
  }
  return null
}

// data.json 已经读完了，先把索引建起来（见 rebuildTokenIndex）
rebuildTokenIndex()

/** 每个接口（除了 sync、login）进门先过这一关：只认通行证 */
function auth(body) {
  const u = userByToken(body.token)
  if (!u) throw fail('登录已失效，请重新登录', { auth: true })
  // 身份白名单：名单非空、这个人不在名单里 → 一个请求都不受理。
  // 放在这里而不是每个处理器各写一遍：这是**同一道门**，写散了早晚有一处漏掉。
  if (!codeAllowed(u.code)) throw fail(ALLOW_ONLY_MSG, { auth: true })
  return u
}

const b64url = (buf) => buf.toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
const fromB64url = (s) => Buffer.from(String(s).replace(/-/g, '+').replace(/_/g, '/'), 'base64')

/** 不论对不对都比较完所有字节，不给人从"快慢"里猜答案的机会 */
const safeEqual = (a, b) => {
  const x = Buffer.from(String(a))
  const y = Buffer.from(String(b))
  return x.length === y.length && timingSafeEqual(x, y)
}

/**
 * 核对"恢复身份"时填的密码明文。存库的是 App 算好的散列串：
 *   v2.<迭代次数>.<盐>.<散列>（PBKDF2-HMAC-SHA256，32 字节，base64url）
 *   v1.<djb2>.<长度>（很老的弱格式）
 */
function verifyPassword(stored, pw) {
  if (!stored) return false
  if (stored.startsWith('v1.')) {
    let h = 5381
    for (let i = 0; i < pw.length; i++) h = (Math.imul(h, 33) ^ pw.charCodeAt(i)) | 0
    // 和 App 里老格式的散列串一模一样：v1.<djb2 的 36 进制>.<密码长度>
    return safeEqual(`v1.${(h >>> 0).toString(36)}.${pw.length}`, stored)
  }
  const [tag, iter, salt, hash] = stored.split('.')
  // 校验用 MAX_VERIFY_ITERATIONS（200 万），**不是**写入侧的 MAX_ITERATIONS（20 万）：
  // 库里存着 30 万轮的老散列时，用 20 万封顶会把正确密码算成不匹配 → 账号永远登不进去
  const rounds = Math.min(Math.floor(Number(iter)) || 0, MAX_VERIFY_ITERATIONS)
  if (tag !== 'v2' || !(rounds > 0) || !salt || !hash) return false
  const calc = b64url(pbkdf2Sync(pw, fromB64url(salt), rounds, 32, 'sha256'))
  return safeEqual(calc, hash)
}

/**
 * 一个**永远匹配不上任何密码**的假散列：随机盐 + 一次真 PBKDF2 现算出来的，
 * 格式和 App 发来的散列一模一样。
 *
 * 只用来把「查无此人」这条快路径的耗时拉齐：以前 `if (!u)` 几微秒就返回，
 * 而账号存在时要跑 10 万轮 PBKDF2（30-80 毫秒）。这点差异隔着网络也统计得出来，
 * 于是 /api/login 又变回了「这个手机号 / 身份码有没有在用」的探针。
 * 10 万轮在模块加载时算一次，之后每次失败登录只是再核对一遍。
 */
const DUMMY_PW_HASH = (() => {
  const salt = randomBytes(16)
  const hash = pbkdf2Sync(randomBytes(16), salt, 100_000, 32, 'sha256')
  return `v2.100000.${b64url(salt)}.${b64url(hash)}`
})()

/**
 * 客户端交上来的散列**得像个真的**才肯写进库。
 *
 * 以前只看 `/^v2\.\d+\./` 这个前缀，等于随便什么字符串都能盖掉真散列：
 * 一个 `v2.1.` 就能把这个账号的密码换成「谁都进不去」，
 * 迭代次数写成天文数字还能让下次登录卡死（verifyPassword 里虽然有封顶，但数据本身已经坏了）。
 *
 * 现在要求 v2 四段齐全、迭代次数落在 [100000, MAX_ITERATIONS]（**这是写入侧的门**，
 * 校验侧用的是另一个常量 [MAX_VERIFY_ITERATIONS]，见那里），并且**盐和散列都得够长**：`v2.100000.A.A` 这种糊弄串一旦写进库，
 * 这个账号从此永远登录不上（真密码用 1 个字符的盐算不出那个 1 字符散列），
 * 而且客户端那边一点异常都看不出来——比"密码错"更难查。
 * 客户端是 16 字节盐 / 32 字节散列的 base64url（22 / 43 个字符），这里取下限 20 / 40。
 *
 * **v1（老弱格式）一律不接受写入**：它只作为历史数据存在，用来核对老密码，不能再新写进来。
 * 不合格返回空串，调用方保留服务器上的原值——不抛错，别因为一个字段打断整次同步。
 */
const HASH_RE = /^v2\.(\d+)\.([A-Za-z0-9_-]+)\.([A-Za-z0-9_-]+)$/
const MIN_SALT_LEN = 20
const MIN_HASH_LEN = 40
function strongEnoughHash(s) {
  const m = HASH_RE.exec(str(s, 200))
  if (!m) return ''
  const iter = Number(m[1])
  if (!Number.isInteger(iter) || iter < 100_000 || iter > MAX_ITERATIONS) return ''
  if (m[2].length < MIN_SALT_LEN || m[3].length < MIN_HASH_LEN) return ''
  return m[0]
}

/**
 * 密码错误记录。两本账：
 *  - `身份码|来源IP`：同一个来源对同一个身份连错 10 次 → 锁（挡爆破）
 *  - `*身份码`：**至少 2 个不同来源**合计错 20 次 → 锁（挡换 IP 继续试）
 *
 * 为什么不只按身份码算：那样谁拿到你的身份码，连错 10 次就能把你在所有设备上的
 * 「重新登录 / 换手机恢复」锁 10 分钟，等于对外提供了一个免费的拒止开关。
 *
 * 把总账降到 10，结果**一个 IP 连错 10 次**就把总账填满，
 * 本人换到别的网络（手机流量、公司）用自己的正确密码也进不去 —— 比还退了一步。
 * 现在总账多两个条件：来源数 ≥ 2 且次数 ≥ 20。单个出口无论错多少次都只能锁住它自己那本账，
 * 换到任何一个新网络都能进；真要分布式打，得先拿出 2 个出口、共 20 次。
 *
 * 白名单保留：本人最近活跃过的那个 IP 只看单来源账，不受总账影响
 * （同一个 NAT 下没法区分，这一点无解，但比「谁都能锁你」强）。
 */
const LOGIN_GLOBAL_MAX_FAILS = 20
const LOGIN_GLOBAL_MIN_SOURCES = 2
const loginFails = new Map()
const failKeyOf = (code, ip) => `${code}|${ip}`
const freshFails = (key, now) => (loginFails.get(key) || []).filter((e) => now - e.t < LOGIN_LOCK_MS)

/** 总账满没满：次数够**且**来源够多才算。只有一个来源时永远不满。 */
function globalLocked(code, now) {
  const list = freshFails(`*${code}`, now)
  if (list.length < LOGIN_GLOBAL_MAX_FAILS) return false
  return new Set(list.map((e) => e.ip)).size >= LOGIN_GLOBAL_MIN_SOURCES
}

/**
 * [owner] 是 login() 里已经查到的那个用户（查无此人是 null）。
 * 传进来就不再全表扫一遍 —— 以前每次调用都 `Object.values(db.users).find(...)`，
 * 而 noteLoginFail 内部又调一次，一次失败请求扫两遍。
 */
function isLoginLocked(code, ip, owner) {
  const now = Date.now()
  if (freshFails(failKeyOf(code, ip), now).length >= LOGIN_MAX_FAILS) return true
  // 本人常用的那个 IP 只看单来源账，不受总账影响
  if (ip && owner && owner.lastIp && owner.lastIp === ip) return false
  return globalLocked(code, now)
}

/**
 * 记一次密码错误；**已经到上限就返回 false**（这一次直接回「太多次了」）。
 * 注意顺序：先看满没满，再记——这样「第 10 次」仍然回「密码不对」，
 * 第 11 次才提示锁定，和原来的次数口径一致。
 */
function noteLoginFail(code, ip, owner) {
  const now = Date.now()
  if (isLoginLocked(code, ip, owner)) return false
  const bump = (key) => {
    const list = freshFails(key, now)
    list.push({ t: now, ip })
    loginFails.set(key, list)
  }
  bump(failKeyOf(code, ip))
  bump(`*${code}`)
  return true
}

/** 登录成功：把这个身份的两本账都清掉 */
function clearLoginFails(code) {
  for (const key of [...loginFails.keys()]) {
    if (key === `*${code}` || key.startsWith(`${code}|`)) loginFails.delete(key)
  }
}

/**
 * 定期清过期条目。不清的话，每试一个不存在的身份码就在 Map 里留一个键，
 * 只增不减，长期跑下去内存会被慢慢吃掉。
 */
const loginFailCleaner = setInterval(() => {
  const now = Date.now()
  for (const [k, list] of loginFails) {
    const keep = list.filter((e) => now - e.t < LOGIN_LOCK_MS)
    if (keep.length) loginFails.set(k, keep)
    else loginFails.delete(k)
  }
}, 60_000)
// 别因为这个定时器让进程「退不掉」（自检脚本要能正常结束）
if (typeof loginFailCleaner.unref === 'function') loginFailCleaner.unref()

/* ---------- 防刷 ---------- */

const hits = new Map()
function rateOk(ip) {
  const now = Date.now()
  let h = hits.get(ip)
  if (!h || now - h.start > RATE_WINDOW_MS) {
    h = { start: now, n: 0 }
    hits.set(ip, h)
  }
  return ++h.n <= RATE_LIMIT
}

/** 登录单独一套计数：全局限流太宽，挡不住「拿一批手机号挨个试」。 */
const loginHits = new Map()
function loginRateOk(ip) {
  const now = Date.now()
  let h = loginHits.get(ip)
  if (!h || now - h.start > RATE_WINDOW_MS) {
    h = { start: now, n: 0 }
    loginHits.set(ip, h)
  }
  return ++h.n <= LOGIN_RATE_LIMIT
}

/**
 * 「加伙伴」按**发起人**单独计数（键是身份编号，不是 IP）：
 * 换 IP 也躲不掉，而合租 / 同一个 NAT 下的几个人也不会互相挤掉额度。
 */
const partnerHits = new Map()
function partnerRateOk(userId) {
  const now = Date.now()
  let h = partnerHits.get(userId)
  if (!h || now - h.start > PARTNER_RATE_WINDOW_MS) {
    h = { start: now, n: 0 }
    partnerHits.set(userId, h)
  }
  return ++h.n <= PARTNER_RATE_LIMIT
}

/**
 * 请求的来源地址。挂在反向代理后面时 remoteAddress 永远是 127.0.0.1，
 * 不读 X-Forwarded-For 的话所有人会共用一个额度（一忙就集体 429）。
 * 这个头谁都能伪造，所以只在 DX_TRUST_PROXY=1（明确知道前面有自己搭的代理）时才信。
 *
 * **取最后一段，不是第一段**：代理追加的值在末尾，
 * 第一段是客户端自己填的 —— 取第一段时每次换一个 X-Forwarded-For 就是一个新额度，限流形同虚设。
 * 没有代理时这个头整个不信（`TRUST_PROXY` 关闭）。
 */
function clientIp(req) {
  if (TRUST_PROXY) {
    const parts = String(req.headers['x-forwarded-for'] || '')
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean)
    const last = parts.length ? parts[parts.length - 1] : ''
    if (last) return last
  }
  return req.socket.remoteAddress || '?'
}

/**
 * 这个请求在外面看起来是 http 还是 https。
 *
 * 为什么需要它：服务进程自己永远只看到明文 HTTP（TLS 被反代 / 隧道剥掉了），
 * 于是管理页里拼出来的「本页地址」会写成 `http://你的域名/admin` —— 点进去浏览器会
 * 直接降级到 80 端口，然后连不上（域名上只开了 443）。这件事在公网部署里 100% 会发生。
 *
 * 判据和 [clientIp] 同一条纪律：**只有明确知道前面有自己搭的代理时才信转发头**
 * （`X-Forwarded-Proto` 谁都能伪造，凭空信它等于让别人能往页面里塞一个假地址）。
 * 取不到 / 不是 http|https 就按 http —— 没有反向代理时这个默认值就是对的。
 */
function requestProto(req) {
  if (TRUST_PROXY) {
    const p = String(req.headers['x-forwarded-proto'] || '').split(',')[0].trim().toLowerCase()
    if (p === 'https' || p === 'http') return p
  }
  // 直接在 Node 里终结 TLS 的部署（本项目不支持，但别在这里撒谎）
  return req.socket && req.socket.encrypted ? 'https' : 'http'
}

/**
 * 这个请求的对外主机名：反代后面优先取 `X-Forwarded-Host`，否则用 `Host` 头。
 * 只用来拼管理页那一行「本页地址」，不参与任何鉴权判断。取不到时回一个明确的占位符，
 * 绝不留空（空的话拼出来是 `https:///admin`，看着像 bug）。
 */
function requestHost(req) {
  if (TRUST_PROXY) {
    const fwd = String(req.headers['x-forwarded-host'] || '').split(',')[0].trim()
    if (fwd) return fwd
  }
  return String(req.headers.host || `127.0.0.1:${PORT}`)
}

setInterval(() => {
  const now = Date.now()
  for (const [ip, h] of hits) if (now - h.start > RATE_WINDOW_MS * 2) hits.delete(ip)
  for (const [ip, h] of loginHits) if (now - h.start > RATE_WINDOW_MS * 2) loginHits.delete(ip)
  for (const [id, h] of partnerHits) if (now - h.start > PARTNER_RATE_WINDOW_MS * 2) partnerHits.delete(id)
  /**
   * 通行证索引只增不减。
   *
   * 每个账号每次重新登录 / 换手机都签一张新证，旧那张虽然已经从 `u.tokens` 里被顶掉了，
   * 但索引里的「token → 身份编号」还留着。`userByToken` 只在**有人再次拿这张旧证来请求**时
   * 才顺手删它，正常客户端根本不会再送来，于是键越攒越多，长期跑下去内存被慢慢吃掉。
   *
   * 判断时必须防 `userById(id)` 为空：`db` 会被整份替换（注销写盘失败回滚、整份重读），
   * 索引可能指向一个已经不存在的账号——那种条目更要删。
   */
  for (const [t, id] of tokenIndex) {
    const u = userById(id)
    if (!u || !(u.tokens || []).some((x) => x && x.t === t)) tokenIndex.delete(t)
  }
}, 60_000).unref()

/* ---------- 伙伴许可：对方能不能看我的任务 ---------- */

/**
 * 「让伙伴看我的任务」的设置：global 是总开关；partners 是对某个伙伴的单独设置（键 = 对方的身份编号）；
 * points 是「给不给看积分」（缺省 true：老客户端任务和积分同一个开关）。
 * 规则：单独设置过的按单独设置；没单独设置过的按总开关；总开关没设过 = 关。
 * 老版本 App 不带这一项 → 关（已有伙伴也按这个算，不回头补）。
 */
function shareOf(v) {
  const s = v && typeof v === 'object' ? v : {}
  // points：给不给伙伴看积分。缺省 true —— 老客户端没有这一项，行为和以前一致
  const out = { global: s.global === true, points: s.points !== false, partners: {} }
  if (s.partners && typeof s.partners === 'object' && !Array.isArray(s.partners)) {
    for (const [k, on] of Object.entries(s.partners)) if (typeof on === 'boolean') out.partners[k] = on
  }
  return out
}

/** 看的人（viewerId）能不能看这个人（owner）的任务。没有看的人 / 没有设置 → 一律不能看 */
const canViewTasks = (owner, viewerId) => {
  if (!viewerId) return false
  const s = shareOf(owner.share)
  return typeof s.partners[viewerId] === 'boolean' ? s.partners[viewerId] : s.global
}

/* ---------- 伙伴视图：把对方的任务和打卡整理成「今天的任务」 ---------- */

/**
 * 连续打卡天数（和 App 里 streakFor 的算法一致）。
 * 入参是这个任务的「打卡日期集合」——由调用方一次性分好组，
 * 不能在这里遍历全部打卡：那是「任务数 × 打卡数」，每个伙伴每次同步都要重算一遍。
 */
function streakOf(days, today) {
  if (!days || days.size === 0) return 0
  let current = 0
  const [y, m, d] = today.split('-').map(Number)
  const cur = new Date(y, m - 1, d)
  if (!days.has(today)) cur.setDate(cur.getDate() - 1)
  for (;;) {
    const s = dayStr(cur)
    if (!days.has(s)) break
    current++
    cur.setDate(cur.getDate() - 1)
  }
  return current
}

/* ---------- 自定义打卡周期（API_VERSION 7） ---------- */

/**
 * 收一份客户端报上来的周期设置（和客户端 `Store.cycleFromJson` / `CycleConfig.ready` 同口径）：
 * `from` 必须是 yy-MM-dd、`days` 2..31、`anchor` 夹到 1..days、槽位去重（同一循环日同一任务留第一条）、
 * 每条的 `time` 必须是 HH:mm（坏值兜底 00:00）、`enabled !== false`。
 * 不合法（缺 from / 天数越界）返回 null = 当没配置。
 */
function cleanCycleConfig(raw) {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null
  const modeId = typeof raw.modeId === 'string' ? raw.modeId.trim().slice(0, 64) : ''
  const from = DAY_RE.test(String(raw.from || '')) ? String(raw.from) : ''
  const days = Number(raw.days)
  if (!from || !Number.isInteger(days) || days < CYCLE_MIN_DAYS || days > CYCLE_MAX_DAYS) return null
  const anchorRaw = Number(raw.anchor)
  const anchor = Number.isInteger(anchorRaw) ? Math.min(Math.max(anchorRaw, 1), days) : 1
  const slots = []
  const seen = new Set()
  for (const s of Array.isArray(raw.slots) ? raw.slots : []) {
    if (!s || typeof s !== 'object' || Array.isArray(s)) continue
    const day = Number(s.day)
    if (!Number.isInteger(day) || day < 1 || day > days) continue
    const taskId = typeof s.taskId === 'string' ? s.taskId.slice(0, 64) : ''
    if (!taskId) continue
    const time = CYCLE_HM_RE.test(String(s.time || '')) ? String(s.time) : '00:00'
    const key = `${day}@${taskId}`
    if (seen.has(key)) continue
    seen.add(key)
    slots.push({ day, taskId, time, enabled: s.enabled !== false })
    if (slots.length >= CYCLE_MAX_SLOTS) break
  }
  return { modeId, from, days, anchor, slots }
}

const cycleKey = (c) => `${c.modeId}\u0000${c.from}`

/** 收一整个周期数组（历史）：逐份清洗、同「模式 + from」留先到的、按 from 升序、最多 CYCLE_MAX_HISTORY 份 */
function cleanCycleHistory(raw) {
  if (!Array.isArray(raw)) return []
  const byKey = new Map()
  for (const c of raw) {
    const clean = cleanCycleConfig(c)
    if (clean && !byKey.has(cycleKey(clean))) byKey.set(cycleKey(clean), clean)
  }
  return Array.from(byKey.values())
    .sort((a, b) => (a.from < b.from ? -1 : a.from > b.from ? 1 : 0))
    .slice(-CYCLE_MAX_HISTORY)
}

/**
 * 同步时收周期设置（只在客户端报 `apiVersion >= 7` 时调用 —— 老客户端不认识这两个字段，
 * 不能因为老客户端同步一次就把服务器上的周期设置抹掉；老客户端也不带 `cycle`/`cycleHistory`）。
 * 带了就整份换掉（以手机为准）；`cycle` 是空 / 不合法 = 没配置，删掉。
 */
function applyCycleConfig(user, body, clientVer = 0) {
  if (clientVer < 7) return
  if ('cycle' in body) {
    const c = cleanCycleConfig(body.cycle)
    if (c) user.cycle = c
    else delete user.cycle
  }
  if ('cycleHistory' in body) user.cycleHistory = cleanCycleHistory(body.cycleHistory)
}

/** 这个账号的周期设置列表（历史 + 当前），按「模式编号 + 生效日」去重、按生效日升序 */
function ownerCycleConfigs(u) {
  const raw = []
  if (Array.isArray(u.cycleHistory)) raw.push(...u.cycleHistory)
  if (u.cycle) raw.push(u.cycle)
  const byKey = new Map()
  for (const c of raw) {
    const clean = cleanCycleConfig(c)
    if (clean) byKey.set(cycleKey(clean), clean)
  }
  return Array.from(byKey.values()).sort((a, b) => (a.from < b.from ? -1 : a.from > b.from ? 1 : 0))
}

/**
 * 某条任务在 `date` 当天套用的循环模式快照（from <= date 且含这条任务槽位里最近的一份）；
 * 多套模式互不影响；没有套用 / 还没生效返回 null。
 */
function cycleConfigForTaskAt(configs, taskId, date) {
  let best = null
  for (const c of configs) {
    if (c.from > date) continue
    if (!c.slots.some((s) => s.taskId === taskId)) continue
    if (!best || c.from >= best.from) best = c
  }
  return best
}

/** 日期字符串按天加减（纯日历运算，不涉及时区） */
function shiftDayStr(dateStr, n) {
  const [y, m, d] = dateStr.split('-').map(Number)
  return new Date(Date.UTC(y, m - 1, d + n)).toISOString().slice(0, 10)
}

/** 两个日期字符串相差多少天（b - a） */
function daysBetweenStr(a, b) {
  const [y1, m1, d1] = a.split('-').map(Number)
  const [y2, m2, d2] = b.split('-').map(Number)
  return Math.round((Date.UTC(y2, m2 - 1, d2) - Date.UTC(y1, m1 - 1, d1)) / 86_400_000)
}

/** `date` 是这份设置的循环第几天（1..days）；早于生效日返回 0（和客户端 cycleDayAt 一致） */
function cycleDayAt(cfg, date) {
  if (!cfg || date < cfg.from) return 0
  const diff = daysBetweenStr(cfg.from, date)
  return ((((cfg.anchor - 1 + diff) % cfg.days) + cfg.days) % cfg.days) + 1
}

/** 本地时区（偏移 tz 分钟）下 `date` 的 `hm` 时刻的毫秒时间戳 */
function localTimeMsTz(date, hm, tz) {
  const [y, m, d] = date.split('-').map(Number)
  const [hh, mm] = hm.split(':').map(Number)
  return Date.UTC(y, m - 1, d, hh, mm, 0, 0) - tz * 60_000
}

/**
 * 某份周期设置下、计划日 `date` 的安排（只含开关开着、任务 `kind === 'cycle'` 且未归档、
 * 建任务当天及以后；同一任务同天只留第一条）。和客户端 `cycleOccurrencesOn` 同口径。
 */
function cycleOccurrencesOn(cfg, tasks, date, tz) {
  const day = cycleDayAt(cfg, date)
  if (!day) return []
  const byId = new Map()
  for (const t of tasks) if (t && t.id) byId.set(t.id, t)
  const seen = new Set()
  const out = []
  for (const s of cfg.slots) {
    if (s.day !== day || !s.enabled) continue
    const t = byId.get(s.taskId)
    if (!t || t.archived || t.kind !== 'cycle') continue
    if (seen.has(t.id)) continue
    seen.add(t.id)
    const createdMs = Date.parse(t.createdAt)
    const created = Number.isFinite(createdMs) ? dateIn(createdMs, tz) : ''
    if (created && created > date) continue
    out.push({ task: t, date, day, time: s.time, deadlineMs: localTimeMsTz(date, s.time, tz) })
  }
  return out.sort((a, b) => a.deadlineMs - b.deadlineMs)
}

/** 某条周期任务在计划日 `date` 的那次安排（按它当天套用的模式快照算）；没有排班 / 休息返回 null */
function cycleOccurrenceForTask(cfg, task, date, tz) {
  const day = cycleDayAt(cfg, date)
  if (!day) return null
  const createdMs = Date.parse(task.createdAt)
  const created = Number.isFinite(createdMs) ? dateIn(createdMs, tz) : ''
  if (created && created > date) return null
  for (const s of cfg.slots) {
    if (s.day !== day || !s.enabled || s.taskId !== task.id) continue
    return { task, date, day, time: s.time, deadlineMs: localTimeMsTz(date, s.time, tz) }
  }
  return null
}

/**
 * 对方「今日页」此刻会显示的周期任务（和客户端 `cycleVisibleAt` 同口径）：
 * 看对方今天的前后一天，每条任务按它当天套用的模式快照算计划日；
 * 计划日的窗口 `[截止 - 20h, 截止 + 3h]` 包含现在才显示。
 * 休息日（开关关）、没排班的循环日、窗口已结束的都不会出现。
 */
function cycleVisibleAt(configs, tasks, today, tz, nowMs) {
  const out = []
  for (const offset of [-1, 0, 1]) {
    const date = shiftDayStr(today, offset)
    for (const t of tasks) {
      if (!t || t.archived || t.kind !== 'cycle') continue
      const cfg = cycleConfigForTaskAt(configs, t.id, date)
      if (!cfg) continue
      const occ = cycleOccurrenceForTask(cfg, t, date, tz)
      if (!occ || occ.deadlineMs <= 0) continue
      if (nowMs >= occ.deadlineMs - CYCLE_EARLY_MS && nowMs <= occ.deadlineMs + CYCLE_LATE_MS) out.push(occ)
    }
  }
  return out.sort((a, b) => a.deadlineMs - b.deadlineMs)
}

/** 某个任务某天有没有排班（开关开着且不是休息日）：有返回那条槽位，没有返回 null */
function cycleSlotFor(cfg, date, taskId) {
  if (!cfg) return null
  const day = cycleDayAt(cfg, date)
  if (!day) return null
  for (const s of cfg.slots) if (s.day === day && s.enabled && s.taskId === taskId) return s
  return null
}

/**
 * 周期任务的当前连续天数（和客户端 `cycleStreakFor` 的 current 同口径）：
 * 只数开关开着的计划日，休息日跳过；有卡 = 非补卡打卡（迟到卡也算）；补卡不算；
 * 过了窗口还没卡（超时）断连；当前这次窗口还没结束且没卡不算断，继续往前数。
 * 从今天往前走到建任务那天（最多 3660 天）。
 */
function cycleStreakOf(u, task, configs, today, tz, nowMs) {
  const createdMs = Date.parse(task.createdAt)
  const born = Number.isFinite(createdMs) ? dateIn(createdMs, tz) : today
  if (born > today) return 0
  const valid = new Set()
  for (const c of u.checkIns || []) {
    if (c && c.taskId === task.id && c.date && !c.makeup) valid.add(c.date)
  }
  let run = 0
  let date = today
  let guard = 0
  while (date >= born && guard <= 3660) {
    guard++
    const cfg = cycleConfigForTaskAt(configs, task.id, date)
    const slot = cfg ? cycleSlotFor(cfg, date, task.id) : null
    if (slot) {
      if (valid.has(date)) run++
      else if (localTimeMsTz(date, slot.time, tz) + CYCLE_LATE_MS > nowMs) {
        // 当前这次窗口还没结束（未到截止，或还在迟到窗口里）且没卡：不算断，继续往前
      } else break
    }
    date = shiftDayStr(date, -1)
  }
  return run
}

/**
 * viewerId = 看的人的身份编号。所有「今天 / 现在几点 / 时区」都按**服务器时钟 + 这个账号自己登记的时区**
 * 算（partnerClockOf）—— 不看请求方报的 today / tz。
 * 没许可（见 canViewTasks）：任务一条都不给，连续天数、最近动态也不给（它们也是从打卡算出来的进度）；
 * 只留昵称和头像。tasksHidden 让对方的 App 知道这是"没开放"而不是"今天没任务"。
 */
function partnerView(u, viewerId) {
  const { today, nowMin, tz, nowMs } = partnerClockOf(u)
  const settle = (u.useCustomSettle && u.settle) || u.settle || '23:00'

  const head = {
    id: u.id,
    nickname: u.nickname,
    avatarColor: u.avatarColor,
    avatarEmoji: u.avatarEmoji || '',
    // 头像照片编号：伙伴拉头像时用；空串 = 没传照片，用底色 + emoji
    avatarImage: str(u.avatarImage, 64),
    // 身份码不下发：它是登录凭据的一半，伙伴没必要知道。
    // 要加一个人，让对方自己把码告诉你，而不是从伙伴列表里翻出来。
  }
  // 没许可：任务、连续天数、最近动态、积分一概不给（积分这个字段直接不下发，不是发 0）
  if (!canViewTasks(u, viewerId)) return { ...head, streak: 0, tasks: [], lastActive: '', tasksHidden: true }
  // 允许看任务、但不给看积分（对方把「积分计算」关了）：积分字段直接不下发。
  // 不下发 0 —— 0 会被显示成「TA 0 分」，那是假话。
  const pointsOk = shareOf(u.share).points
  const points = u.score && Number.isFinite(u.score.total) ? u.score.total : 0

  const todayDone = new Map()
  // 周期任务要按「计划日」找打卡记录（提前打卡记在计划日上，不一定等于今天）
  const doneByTaskDate = new Map()
  const lastDone = new Map()
  // 顺便按任务把打卡日期分好组：算连续天数时只看自己那一组，不用每个任务都扫一遍全部打卡
  const daysByTask = new Map()
  let lastAt = ''
  for (const c of u.checkIns) {
    if (c.date === today) todayDone.set(c.taskId, c)
    if (c.taskId && c.date) doneByTaskDate.set(`${c.taskId}@${c.date}`, c)
    const prev = lastDone.get(c.taskId)
    if (!prev || String(c.at || '') > String(prev.at || '')) lastDone.set(c.taskId, c)
    if (typeof c.at === 'string' && c.at > lastAt) lastAt = c.at
    if (c.taskId && c.date) {
      let days = daysByTask.get(c.taskId)
      if (!days) {
        days = new Set()
        daysByTask.set(c.taskId, days)
      }
      days.add(c.date)
    }
  }

  const item = (t, rec) => {
    const deadline = t.deadline || settle
    const done = !!rec
    // 任务图片按天归属：伙伴视图只给「今天」那组，往天的图彻底不下发
    const images = cleanTaskImages(t.dayImages && typeof t.dayImages === 'object' ? t.dayImages[today] : undefined)
    return {
      title: clip(t.title, 60),
      color: str(t.color, 20),
      done,
      late: !done && nowMin > toMinutes(deadline),
      deadline,
      doneAt: done ? hmIn(rec.at, tz) : undefined,
      // 任务图片编号：只有「允许看任务」的人才会拿到 tasks（见上面的门槛），
      // 图片本身走 /api/imageGet，会在那边再按「是不是伙伴 + 有没有任务查看许可」核一遍
      ...(images.length ? { images } : {}),
    }
  }

  /**
   * 自定义打卡周期的一次安排：`done` 按这次「计划日」有没有打卡记录算；
   * `late` 和对方今日页同口径（未打卡且已过本次截止时刻）；图片仍取今天上传的那组
   * （和客户端一致：周期任务的图也是按上传当天挂的）。
   */
  const cycleItem = (occ, rec) => {
    const done = !!rec
    const images = cleanTaskImages(occ.task.dayImages && typeof occ.task.dayImages === 'object' ? occ.task.dayImages[today] : undefined)
    return {
      title: clip(occ.task.title, 60),
      color: str(occ.task.color, 20),
      done,
      late: !done && nowMs > occ.deadlineMs,
      deadline: occ.date === today ? occ.time : `${occ.date.slice(5).replace('-', '/')} ${occ.time}`,
      doneAt: done ? hmIn(rec.at, tz) : undefined,
      ...(images.length ? { images } : {}),
    }
  }

  const tasks = []
  let streak = 0
  // 周期任务：只传对方今日页此刻真的会显示的那几次（提前 20h 窗口 + 迟到 3h 窗口内；
  // 休息日、没排班的循环日、窗口已过的一律不传），规则与客户端 cycleVisibleAt 一致。
  const configs = ownerCycleConfigs(u)
  const cycleByTask = new Map()
  if (configs.length) {
    for (const occ of cycleVisibleAt(configs, u.tasks || [], today, tz, nowMs)) {
      const list = cycleByTask.get(occ.task.id)
      if (list) list.push(occ)
      else cycleByTask.set(occ.task.id, [occ])
    }
  }
  for (const t of u.tasks) {
    if (t.archived) continue
    if (t.kind === 'cycle') {
      const occs = cycleByTask.get(t.id) || []
      for (const occ of occs) tasks.push(cycleItem(occ, doneByTaskDate.get(`${t.id}@${occ.date}`) || null))
      // 连续天数按周期规则：只数开关开着的计划日（跳过休息日），迟到卡算有卡，补卡不算，超时断连
      if (occs.length) streak = Math.max(streak, cycleStreakOf(u, t, configs, today, tz, nowMs))
      continue
    }
    if (t.kind === 'todo') {
      // 一次性待办：到期日 ≤ 今天且还没做，或者就是今天做完的
      if (!t.dueDate || t.dueDate > today) continue
      const rec = lastDone.get(t.id)
      if (rec && rec.date !== today) continue
      tasks.push(item(t, rec && rec.date === today ? rec : null))
    } else {
      const wd = Array.isArray(t.weekdays) ? t.weekdays : []
      if (wd.length && !wd.includes(dayOfWeek(today))) continue
      const created = t.createdAt ? dateIn(Date.parse(t.createdAt), tz) : ''
      if (created && created > today) continue
      tasks.push(item(t, todayDone.get(t.id)))
      streak = Math.max(streak, streakOf(daysByTask.get(t.id), today))
    }
  }

  const lastActive = lastAt && dateIn(Date.parse(lastAt), tz) === today ? `${hmIn(lastAt, tz)} 打卡` : '今天还没打卡'

  return {
    ...head,
    ...(pointsOk ? { points } : { pointsHidden: true }),
    streak,
    tasks,
    lastActive,
  }
}

const dayOfWeek = (dateStr) => {
  const [y, m, d] = String(dateStr).split('-').map(Number)
  return new Date(y, m - 1, d).getDay()
}

/* ---------- 身份登记 ---------- */

const CODE_RE = /^[A-Z2-9]{8}$/
/**
 * 身份编号的格式：App 用的是 UUID（36 位含连字符），这里放宽到字母数字下划线连字符。
 * 必须校验，因为它会被当成对象的键直接写进 db.users：
 * 传 "__proto__" 时 `db.users['__proto__'] = {...}` 是「改原型」而不是「加一条」，
 * 会把整个用户表的原型链换掉。下面单独把这三个键名字挡掉。
 */
const ID_RE = /^[A-Za-z0-9_-]{1,64}$/
const RESERVED_IDS = new Set(['__proto__', 'prototype', 'constructor'])

/** 登记或更新一个身份。身份码、手机号不能和别的身份撞；通行证列表原样保留 */
function upsertUser(me) {
  const id = str(me.id, 64)
  if (!id) throw new Error('身份缺少编号')
  if (!ID_RE.test(id) || RESERVED_IDS.has(id)) throw new Error('身份编号格式不对')
  const prev = db.users[id] || { partners: [] }
  /**
   * 身份码：**带了就校验、没带就沿用原来的**。
   * 客户端只在身份码变了的时候才带这个字段——它是登录凭据的一半，
   * 每 5 秒重发一次等于每 5 秒多送半把钥匙（明文 http 下尤其如此）。
   * 新用户第一次同步必然带着它，所以「新账号必须有身份码」这条不变。
   *
   * **这条兜底要保留**：老服务端没有它，收到不带
   * `code` 的请求会直接判「身份码格式不对」。所以客户端**不能无条件省略**，
   * 只能看 `apiVersion`（见 [API_VERSION] 和客户端 `Wire.me`）——否则老服务端上会变成
   * 「成功一次、失败一次」的交替，用户每天都会看到同步在报错。
   */
  const sentCode = str(me.code, 8).toUpperCase()
  const prevCode = str(prev.code, 8).toUpperCase()
  /**
   * 纵深防御：**已存在的账号不能在带一个新身份码的情况下被合并写回**。
   *
   * 唯一合法的改码路径是「本人 + 原码 + 密码 / 有效通行证」，那条路自己会先确认身份，
   * 到这里的 code 一定和库里一致。能走到这里的「不同码」只可能是冒名：正常客户端只有
   * 首次登记（prev 为空）才会带 code，之后要么不带、要么带和服务器相同的那一个。
   */
  if (prev.id && sentCode && prevCode && sentCode !== prevCode) throw new Error('身份码与已有身份不匹配')
  const code = sentCode || prevCode
  const nickname = clip(me.nickname, 30) || '我'
  if (!CODE_RE.test(code)) throw new Error('身份码格式不对')
  /**
   * 密码散列：只收"像个真的"（见 [strongEnoughHash]）。
   * 不合格就保留服务器原值并记一行调试日志，不抛错打断同步。
   */
  const rawPw = str(me.pw, 200)
  const freshPw = strongEnoughHash(rawPw)
  if (rawPw && !freshPw && DEBUG) log(`[调试] sync  收到不合格的密码散列，保留服务器原值：${mask(id, 2)}`)
  /**
   * 手机号：**带了就覆盖，没带就保留**。
   * 客户端只在手机号变了的时候才带这个字段（免得每 5 秒重发一次），
   * 所以「没这个键」= 没改；「键是空串」= 用户解绑了，要真的清掉。
   */
  const phone = 'phone' in me ? str(me.phone, 11) : str(prev.phone, 11)

  for (const other of Object.values(db.users)) {
    if (other.id === id) continue
    if (other.code === code) throw new Error('这个身份码已经被别人登记了')
    if (phone && other.phone === phone) throw new Error('这个手机号已经被别人登记了')
  }

  // 减分起点：两台设备（原手机 / 恢复后的新手机）取更早的那天，恢复后才不会把旧账漏掉
  const sincePrev = /^\d{4}-\d{2}-\d{2}$/.test(String(prev.pointsSince || '')) ? prev.pointsSince : ''
  const sinceNew = /^\d{4}-\d{2}-\d{2}$/.test(String(me.pointsSince || '')) ? me.pointsSince : ''
  const fin = (v) => (typeof v === 'number' && Number.isFinite(v) ? v : 0)
  /**
   * 头像照片编号：和 phone 同一个口径——
   * **带了就以客户端为准（空串 = 恢复默认头像）**，没带沿用原值。
   * 换头像 / 清除头像时顺手把上一张头像文件删掉（只删自己名下、kind 是 avatar 的）。
   */
  const prevAvatar = str(prev.avatarImage, 64)
  const sentAvatar =
    'avatarImage' in me ? (IMAGE_ID_RE.test(str(me.avatarImage, 64)) ? str(me.avatarImage, 64) : '') : null
  if (sentAvatar !== null && sentAvatar !== prevAvatar && prevAvatar) dropOwnedImage(prevAvatar, id, 'avatar')
  db.users[id] = {
    ...prev,
    // 老版本没存过这几项：保证都是数组，后面遍历才不会炸
    tasks: Array.isArray(prev.tasks) ? prev.tasks : [],
    checkIns: Array.isArray(prev.checkIns) ? prev.checkIns : [],
    points: Array.isArray(prev.points) ? prev.points : [],
    // 已删除打卡记录的墓碑：只存记录编号，不存内容
    deletedCheckIns: Array.isArray(prev.deletedCheckIns) ? prev.deletedCheckIns : [],
    tokens: Array.isArray(prev.tokens) ? prev.tokens : [],
    partners: Array.isArray(prev.partners) ? prev.partners : [],
    id,
    code,
    nickname,
    avatarColor: str(me.avatarColor, 20),
    avatarEmoji: str(me.avatarEmoji, 8),
    // 头像照片编号：没带 = 沿用原值；带了（含空串）= 换 / 清除
    avatarImage: sentAvatar !== null ? sentAvatar : prevAvatar,
    phone,
    // 老版本的 App 可能带上一个空的 pw：不能用空串把已经设好的密码抹掉
    // （抹掉就变成「没设过密码的账号」，那正是可以被顶替的那种身份）
    // 不合格的散列同样落到「保留原值」这一支（见上面 freshPw）
    pw: freshPw || str(prev.pw, 200) || '',
    settle: HM_RE.test(String(me.settle || '')) ? me.settle : '23:00',
    useCustomSettle: !!me.useCustomSettle,
    // 积分：手机算好的两个数，服务器只存和转发，不做加减
    score: { today: fin(me.points?.today), total: fin(me.points?.total) },
    pointsSince: sincePrev && (!sinceNew || sincePrev < sinceNew) ? sincePrev : sinceNew,
    // 伙伴许可：App 带了就整份换掉（和 nickname 这些一样，以手机上的为准）；没带（老版本）就留着原来的
    share: me.share && typeof me.share === 'object' ? shareOf(me.share) : shareOf(prev.share),
    lastSeen: nowIso(),
  }
  return db.users[id]
}

/** 给「恢复身份」用的公开资料：不含密码散列、通行证 */
const publicProfile = (u) => ({
  id: u.id,
  code: u.code,
  nickname: u.nickname,
  avatarColor: u.avatarColor,
  avatarEmoji: u.avatarEmoji || '',
  // 头像照片编号：没有 / 老账号是空串，客户端回退到「底色 + emoji」
  avatarImage: str(u.avatarImage, 64),
  phone: u.phone || '',
  settle: u.settle || '23:00',
  useCustomSettle: !!u.useCustomSettle,
})

const getUser = (id) => {
  const u = userById(id)
  if (!u) throw new Error('身份还没登记，先同步一次')
  return u
}

/**
 * 按编号取用户。必须用 hasOwnProperty 判断：
 * db.users 是普通对象，查 `db.users['__proto__']` 会拿到 Object.prototype（一个"看起来存在"的对象）。
 * 编号由客户端提供，这一下能把「原型上的键」彻底排除在用户表之外。
 */
function userById(id) {
  const k = str(id, 64)
  return Object.prototype.hasOwnProperty.call(db.users, k) ? db.users[k] : null
}

const isPartner = (u, id) => (u.partners || []).includes(id)
const addPartnerBoth = (a, b) => {
  for (const [x, y] of [
    [a, b],
    [b, a],
  ]) {
    if (!isPartner(x, y.id)) x.partners = [...(x.partners || []), y.id]
  }
}
const removePartnerBoth = (a, b) => {
  a.partners = (a.partners || []).filter((id) => id !== b.id)
  b.partners = (b.partners || []).filter((id) => id !== a.id)
  // 不是伙伴了，给对方的单独许可一并清掉
  a.share = shareOf(a.share)
  b.share = shareOf(b.share)
  delete a.share.partners[b.id]
  delete b.share.partners[a.id]
}
/** 两个人之间还没处理的申请（不管谁发给谁） */
const pendingBetween = (aId, bId) =>
  db.requests.filter((r) => r.status === 'pending' && ((r.from === aId && r.to === bId) || (r.from === bId && r.to === aId)))

/** 按身份码或手机号找人，格式不对、找不到都如实说 */
function findUser(body) {
  const by = body.by === 'phone' ? 'phone' : 'code'
  const key = str(body.key, 11).toUpperCase()
  if (by === 'phone' && !/^1\d{10}$/.test(key)) throw new Error('手机号格式不对')
  if (by === 'code' && !CODE_RE.test(key)) throw new Error('身份码是 8 位字母或数字')
  const target = Object.values(db.users).find((u) => u[by] === key)
  if (!target) throw new Error('没找到这个人。让对方先打开 App、连上服务器')
  return target
}

/** 给某人塞一条系统性质的通知（申请结果、被解除伙伴），和鼓励 / 夸奖走同一个通知列表 */
function pushNotice(toId, fromId, fromName, text) {
  db.messages.push({ id: randomBytes(8).toString('hex'), kind: 'result', from: fromId, to: toId, fromName, line: '', text, at: nowIso() })
  if (db.messages.length > MAX_MESSAGES) db.messages = db.messages.slice(-MAX_MESSAGES)
}

/**
 * 本次同步撞到的那一条配额上限。
 *
 * 原来是 `throw`：一个字段超限，**整个** `/api/sync` 就失败，聊天、伙伴、通知、申请一并拿不到
 * ——「打卡记录满了」把「看消息」也一起停掉，代价和收益完全不成比例。
 *
 * 现在：跳过这一类的写入（`user[field]` 和 `user[field+'Hash']` 都保持原值，绝不能假装存下来，
 * 否则客户端下一轮指纹对得上、就再也不重传了），其余字段照常处理，并把事实放进回包的 `quota`。
 * 客户端拿到 `quota` 之后会暂停上传这一类，等本地条数降下来再补一次。
 *
 * 用模块级变量收集，是因为 `api.sync` 整个函数体是同步执行的（Node 单线程，走到底不会被打断）：
 * 进来先清空、回包时读走，不存在两个请求互相覆盖的窗口。
 * 一个真实客户端一次只可能撞一类（三类的体积差着量级），所以取第一条就够。
 */
let quotaHits = []

/**
 * 记一条配额超限。[field] 和客户端那套字段名同一套。
 *
 * 以前只记第一条，结果是「两类同时超限」时客户端只能暂停一类：它按第 1 条暂停 checkIns，
 * 下一轮 tasks 照常上行 → 服务器又报 tasks → 客户端改停 tasks，checkIns 又上行……
 * 两类交替、每 5 秒重传几 MB，提示还在两类之间横跳（QA 实测）。
 * 现在全部记下来，回包同时给 `quota`（第一条，兼容只认单条的客户端）和 `quotas`（全量）。
 */
function noteQuota(field, limit, current) {
  if (quotaHits.some((h) => h.field === field)) return
  quotaHits.push({ field, limit, current })
}

/**
 * 任务 / 打卡的增量上传：带了数组就整份存；没带数组就对哈希，对不上让 App 重传；什么都没带 = 没变化
 *
 * [max] 是这个人这一类记录的条数上限。[legacy] 表示对面是老客户端。
 *
 * 超限时**分两条路**：
 *  - 新客户端（`apiVersion >= 2`）：跳过这一类、回包 `quotas`。它认识 `quota`，会暂停上传这一类，
 *    其余数据照常同步；
 *  - **老客户端：必须继续 `throw`**。老 `pushOnce` 成功分支无条件写
 *    `ackedTasks = hashes.tasks`，它们又完全不知道 `quota` / `quotas` 这两个键 ——
 *    给它们「跳过」的结果是：界面显示「同步成功」、那批记录**永远到不了服务器**、
 *    而且下一轮指纹对得上就不再重传（QA 实测：老客户端 × 新服务端，5 轮后服务器 `tasks = 0`）。
 *    那是把「看得见的失败」换成「看不见的丢数据」，方向反了。宁可让它看见失败，
 *    它会把这句话显示给用户（措辞沿用那句，只在后面补全「这次的内容都没有保存」——
 *    这条路是整包打回，昵称、结算时间这些跟配额无关的字段也没落）。
 *
 * **这两条不能合并成一条**：这条分支存在的前提就是「对面不认识 quotas」，
 * 等老客户端淘汰掉，`legacy` 这一整段才能删。
 */
/**
 * 老客户端撞上限时回的那句话（只走 `legacy` 这条路，新客户端走 `quotas`）。
 *
 * 后半句「这次的内容都没有保存」不是修辞：这条路是**整包打回** —— 连昵称、结算时间这些
 * 跟配额无关的字段也不会落盘。只说「记录太多」，用户会以为只有记录的问题，不知道自己
 * 刚改的昵称也没保存。
 */
const LEGACY_OVER_QUOTA = '这个账号的记录太多了，先清理一些再同步（这次的内容都没有保存）'

/**
 * 老客户端超限的**前置判据**：在动任何人的数据之前先判，判不过直接抛 [LEGACY_OVER_QUOTA]。
 *
 * 为什么不能只在 [applyDelta] 里抛：`upsertUser(me)` 会先把昵称这些字段改进内存，然后
 * `applyDelta` 才抛错 —— 内存里那份改动会挂在那儿，下一次任何请求触发的 150 毫秒延迟存盘
 * 就把它写下去了，于是「这次的内容都没有保存」变成假话（自检里实测过一次：昵称落了盘）。
 * 现在这个判据摆在 `upsertUser` 之前，抛错时内存和磁盘都还没动过。
 *
 * 只在 `legacy` 时调用；新客户端仍按类跳过、回 `quotas`。
 */
function assertLegacyQuotaFits(body) {
  const limits = [
    ['tasks', MAX_USER_TASKS],
    ['checkIns', MAX_USER_CHECKINS],
    ['points', MAX_USER_POINTS],
  ]
  for (const [field, max] of limits) {
    const list = body[field]
    if (Array.isArray(list) && list.length > max) throw new Error(LEGACY_OVER_QUOTA)
  }
}

function applyDelta(user, body, field, max, legacy = false, today = '') {
  const hash = str(body[`${field}Hash`], 64)
  if (Array.isArray(body[field])) {
    // 任务带着按天图片：收成 dayImages（合法日期 → 合法编号，每天最多 20 张）；
    // 老客户端只带平铺 images → 按这次同步的今天归到当天；没有图就是空对象（不影响任何行为）
    const list = field === 'tasks'
      ? arr(body[field]).map((t) => taskForStore(t, today))
      : arr(body[field])
    if (list.length > max) {
      // 兜底（正常走不到这里：legacy 的判据在 [assertLegacyQuotaFits] 里，早于任何写入）
      if (legacy) throw new Error(LEGACY_OVER_QUOTA)
      // 不写入、也不记指纹：客户端下一轮发现指纹对不上会重传一次（这是对的）；
      // 它读到 quota 之后会暂停上传这一类，直到本地条数降下来。
      noteQuota(field, max, list.length)
      return
    }
    user[field] = list
    user[`${field}Hash`] = hash
    return
  }
  if (hash && hash !== (user[`${field}Hash`] || '')) throw fail('数据版本对不上，需要完整同步一次', { needFull: true })
}

/**
 * 合并「已删除打卡记录」的墓碑。
 *
 * 只在客户端报了 `apiVersion >= 6` 时才调用：老客户端不带 `deletedCheckIns`，
 * 它们的数据里也不该被凭空加墓碑。口径：
 *  - 和服务器原有的墓碑取并集、去重，只留最近 [MAX_CHECKIN_TOMBSTONES] 条；
 *  - 再把 `user.checkIns` 里编号命中墓碑的记录滤掉（就算这次请求没带 checkIns 数组，
 *    或者旧副本从哪条路径混了进来，也不会「删了又活」）；
 *  - 只认字符串编号，单条截到 128 字符，防止别人把大对象塞进墓碑撑爆 data.json。
 */
function applyDeletedCheckIns(user, body, clientVer = 0) {
  const prev = Array.isArray(user.deletedCheckIns) ? user.deletedCheckIns : []
  // 只收新客户端（apiVersion >= 6）报上来的墓碑；老客户端即使误带也不采信
  const incoming = clientVer >= 6 && Array.isArray(body.deletedCheckIns)
    ? body.deletedCheckIns
        .filter((x) => typeof x === 'string' && x.trim() !== '')
        .map((x) => x.trim().slice(0, 128))
    : []
  if (incoming.length) {
    const merged = []
    const seen = new Set()
    for (const id of prev.concat(incoming)) {
      if (seen.has(id)) continue
      seen.add(id)
      merged.push(id)
    }
    user.deletedCheckIns = merged.slice(-MAX_CHECKIN_TOMBSTONES)
  } else if (!Array.isArray(user.deletedCheckIns)) {
    user.deletedCheckIns = []
  }
  if (user.deletedCheckIns.length && Array.isArray(user.checkIns) && user.checkIns.length) {
    const dead = new Set(user.deletedCheckIns)
    const kept = user.checkIns.filter((c) => !(c && dead.has(c.id)))
    if (kept.length !== user.checkIns.length) user.checkIns = kept
  }
}

/* ---------- 各接口 ---------- */

/**
 * 请求里的 `since` 解析成「只看这之后的新内容」的毫秒线（出来）。
 *
 * **`/api/sync` 和 `/api/poll` 必须共用这一个口径**：两个接口各写一份，早晚会漂移，
 * 而漂移的表现是「某个时刻发来的消息有时收得到、有时收不到」——最难定位的一类问题。
 *
 * - 值不是字符串 / `Date.parse` 解析不出来 → `-Infinity` = 从头带（和原来一样）；
 * - **减 1000ms 容差**：客户端报的是上一次回包里的 `serverTime`，服务器写消息和回包之间
 *   可能差几毫秒，不减容差就会把「刚好卡在同一毫秒」的新消息漏掉。
 */
function sinceMsOf(body) {
  const since = typeof body.since === 'string' ? Date.parse(body.since) : NaN
  return Number.isNaN(since) ? -Infinity : since - 1000
}

/**
 * 一次「我该看到的伙伴侧内容」：通知、聊天、待处理申请、我发出的申请（出来）。
 *
 * `/api/sync` 和 `/api/poll` 共用这一段：原来它内联在 `sync` 里，poll 如果复制一份，
 * 以后改过滤规则（比如「解除伙伴后旧聊天不再下发」）只改一处、另一处照旧漏，
 * 于是同一个人的消息在两条通道上表现不一致。**只留一份。**
 *
 * 返回的四个数组口径与抽取前**一字不差**：`sync` 的回包不变（老客户端不受影响）。
 *
 * [sinceMs] 已经是「毫秒线」（见 [sinceMsOf]），`-Infinity` = 全量。
 */
function collectFanout(user, sinceMs) {
  const messages = []
  for (const m of db.messages) {
    if (Date.parse(m.at) < sinceMs) continue
    // 申请结果这类系统通知只给收件人看，不算发件人"发出的记录"
    if (m.from === user.id && m.kind !== 'result') {
      messages.push({ id: m.id, kind: m.kind, fromId: m.to, fromName: '你', text: m.text, at: m.at, read: true, outgoing: true })
    } else if (m.to === user.id) {
      // 申请结果这类通知，服务器上写好了整句；鼓励 / 夸奖要拼成"某某 夸了你：xxx"
      const text = m.kind === 'result' ? m.text : `${m.fromName} ${m.kind === 'praise' ? '夸了你' : '给你打了个气'}：${m.line}`
      messages.push({ id: m.id, kind: m.kind, fromId: m.from, fromName: m.fromName, text, at: m.at, read: false })
    }
  }
  // 聊天只带回现在还是伙伴的那部分；解除伙伴后旧聊天不再出现
  const partnerIds = new Set(user.partners || [])
  const chats = db.chats
    .filter((c) => Date.parse(c.at) >= sinceMs)
    .filter((c) => (c.from === user.id ? partnerIds.has(c.to) : c.to === user.id && partnerIds.has(c.from)))
    .map((c) => ({ id: c.id, partnerId: c.from === user.id ? c.to : c.from, mine: c.from === user.id, text: c.text, at: c.at, read: c.from === user.id }))

  // 别人发给我的、还没处理的申请；我发出去的、还在等的申请
  const requests = db.requests
    .filter((r) => r.status === 'pending' && r.to === user.id)
    .map((r) => ({
      id: r.id,
      fromId: r.from,
      fromName: r.fromName,
      avatarColor: str(db.users[r.from]?.avatarColor, 20),
      avatarImage: str(db.users[r.from]?.avatarImage, 64),
      at: r.at,
    }))
  const outgoing = db.requests
    .filter((r) => r.status === 'pending' && r.from === user.id)
    // **不带昵称**：对方还没同意，我这边没有任何界面非要知道他叫什么。
    // 以前这里读 `db.users[r.to].nickname`，等于「发一条申请 → 再同步一次」就能把
    // 任意身份码 / 手机号换成真名，配合枚举就是一份通讯录。客户端按「对方」显示。
    .map((r) => ({ id: r.id, toId: r.to, at: r.at }))

  return { messages, chats, requests, outgoing }
}

const api = {
  /**
   * 上送我的任务和打卡，带回伙伴列表、通知、聊天、伙伴申请。
   * 也是"进门"：第一次来 = 登记；**登记过之后一律凭通行证进门**，回复里带一张有效通行证。
   */
  sync(body, ip) {
    const clock = clockOf(body)
    const me = body.me || {}
    // 每次请求开头清一次，回包时才读（见 [noteQuota]）
    quotaHits = []
    /**
     * 对面是哪一代客户端（新客户端在**请求体**里也带 `apiVersion: 2`）。
     * 缺省 0 = 老，它们不知道这个键。
     */
    const clientVer = Number(body.apiVersion) || 0
    const id = str(me.id, 64)
    const existing = userById(id)
    /**
     * 身份白名单：**新登记**要先过。
     *
     * 必须在这里判、必须早于 `upsertUser`：那个函数一执行就把昵称、`lastSeen`、通行证这些
     * 改进内存了，之后才抛错的话，下一次任何请求触发的 150 毫秒延迟存盘会把它写进 data.json
     * ——「拒绝登记」变成「登记了一半」，和「这次的内容都没有保存」是同一类坑。
     * 已有身份不走这条，走下面 `if (existing)` 里那句（名单外的通行证立刻作废）。
     */
    if (!existing && !codeAllowed(str(me.code, 8).toUpperCase())) throw fail(ALLOW_NEW_MSG)
    let token = null
    if (existing) {
      const byToken = userByToken(body.token)
      if (byToken && byToken.id !== id) throw fail('登录已失效，请重新登录', { auth: true })
      /**
       * 身份白名单：**已经登录过的身份也要判**，不能只拦新登记。
       *
       * 为什么非加不可：sync 走的是 `userByToken` 而不是 [auth]，少了这一句就等于
       * 「把某人从 DX_ALLOW_CODES 删掉之后，他那台手机只要通行证没过期（30 天）就照常同步」
       * —— 管理员以为踢掉了、其实没踢，而且要等 30 天才自动失效。这不是"口径"，是漏洞。
       *
       * 位置：紧跟在「是不是同一个身份」之后。顺序不能反 —— 先确认这台设备配不配说这个身份的话
       * （原有那句，防串号），再确认这个身份在这台服务器上还开不开放。两句都带 `auth: true`，
       * 客户端那边表现一致（都会回到登录页），文案分别用各自的既有常量，不新造。
       */
      if (byToken && !codeAllowed(byToken.code)) throw fail(ALLOW_ONLY_MSG, { auth: true })
      if (!byToken) {
        // 登记过的身份，没有有效通行证就必须重新登录（/api/login 会发新的一张）。
        // **这里不区分「有没有设过密码」**：以前的写法对没设密码的老账号直接放行，
        // 而身份编号在伙伴之间是天然公开的（partnerView 里就带着），
        // 等于任何人报上对方的编号就能把身份整个覆盖、再领走一张通行证。
        // **也不能在这里「密码散列对得上就补发」**：否则被顶下线的那台手机自己又签一张，
        // 两台手机就会来回互踢，谁也停不下来。
        throw fail('这个账号在另一台手机上登录了，请重新登录', { auth: true, kicked: true })
      }
      token = str(body.token, 128)
    }
    /**
     * 老客户端超限要在**动任何数据之前**就判掉（见 [assertLegacyQuotaFits]）：
     * `upsertUser` 一执行就把昵称改进内存了，之后再抛错，那句「这次的内容都没有保存」
     * 会被下一次请求的延迟存盘打成假话。
     */
    const legacy = clientVer < 2
    if (legacy) assertLegacyQuotaFits(body)
    const user = upsertUser(me)
    /**
     * 把客户端报的时区登记在这个账号上（clockOf 已把它限制在 ±840，
     * 没报 / 报坏了就是服务器自己的时区）。看伙伴时「对方今天」用服务器时钟 + 这个时区算，
     * 不再信看的人请求里报的 today / tz。
     */
    if (user.tz !== clock.tz) user.tz = clock.tz
    /**
     * 的过渡期回声：
     *
     * 老客户端用 `o.optString("phone", "")` 判断「服务器上有没有我的手机号」，
     * 回包里没有 `phone` 键就恒为空串 → 每 5 秒重传一次手机号明文。
     *
     * **判据必须是「对面是谁」，不能是「这次请求带没带」**：只按「带了才回声」的话，
     * 老客户端收到回声 → 下一轮以为服务器已经有了、就不带 → 回包里又没有 phone →
     * 它又判定「服务器上没有」→ 再发。实测 6 轮是 `SEND+ECHO / ---- / SEND+ECHO / ----`，
     * 只把重传频率减半（QA 实测）。
     *
     * 现在是：`clientVer < 2`（老客户端）且这个人**有手机号** → 每轮都带明文；
     * `clientVer >= 2`→ 一律不带，它们只看 `hasPhone` / `phoneHash`。
     *
     * **过渡期兼容，不是永久设计**：等下个大版本把老客户端淘汰掉，
     * 这个键连同 `clientVer` 的这段判断一起删。
     */
    const phoneForLegacy = clientVer < 2 ? (user.phone || '') : ''
    if (!token) token = issueToken(user)
    // 记住这台设备最近从哪个出口来：登录锁的总账对这个 IP 放行（见 isLoginLocked）。
    // 跟着下面那次 save 一起落盘，不额外写一次盘。
    if (ip && user.lastIp !== ip) user.lastIp = ip
    // 老客户端（不认识 quotas）撞上限时要看得见失败，见 [assertLegacyQuotaFits] / [applyDelta]
    // （`legacy` 在上面已经判过一次了）
    applyDelta(user, body, 'tasks', MAX_USER_TASKS, legacy, clock.today)
    applyDelta(user, body, 'checkIns', MAX_USER_CHECKINS, legacy)
    applyDelta(user, body, 'points', MAX_USER_POINTS, legacy)
    // 删除打卡记录的墓碑：新客户端才会带墓碑上行；但「按已存墓碑滤掉 checkIns」
    // 对所有客户端都做，免得老客户端拿旧副本把删掉的记录又同步回来
    applyDeletedCheckIns(user, body, clientVer)
    // 自定义打卡周期：只收 apiVersion >= 7 客户端报的 cycle / cycleHistory
    applyCycleConfig(user, body, clientVer)
    save()

    // 只带上次之后的新内容；since 由 App 报（上一次回复里的 serverTime），坏值 = 从头带
    // （解析口径抽在 [sinceMsOf] 里，/api/poll 用的是同一个函数）
    const sinceMs = sinceMsOf(body)

    // 通知 / 聊天 / 申请 / 我发出的申请：和 /api/poll 共用一份（见 [collectFanout]）
    const { messages, chats, requests, outgoing } = collectFanout(user, sinceMs)

    const partners = (user.partners || []).map((pid) => db.users[pid]).filter(Boolean).map((u) => partnerView(u, user.id))

    return {
      token,
      partners,
      messages,
      chats,
      requests,
      outgoing,
      hashes: { tasks: user.tasksHash || '', checkIns: user.checkInsHash || '', points: user.pointsHash || '' },
      // 服务器这边到底有没有这个身份的密码 / 手机号。
      // 客户端靠它发现「我以为传过了，其实服务器上没有」（data.json 被回滚 / 重装服务器），
      // 不然 sentPw 一直等于当前值，就永远不再补传，换机恢复时会听到「没设过密码」。
      hasPw: !!user.pw,
      // 手机号回**指纹**，不回明文。客户端只比「是不是同一个」，
      // 原文它本来就有。字段名从 phone 改成 hasPhone + phoneHash，老客户端不读，不受影响。
      hasPhone: !!user.phone,
      phoneHash: user.phone ? fnv1a(`phone:${user.phone}`) : '',
      // 接口版本：客户端只在这里 >= 2 时才敢省略身份码（见 [API_VERSION]）
      apiVersion: API_VERSION,
      // /的过渡期回声：只对老客户端（请求里没带 apiVersion 或 < 2）放，且只放它自己的那份
      ...(phoneForLegacy ? { phone: phoneForLegacy } : {}),
      // 有一类（或几类）记录超了上限：这些类没存进来，其余字段都正常（见 [noteQuota]）。
      // `quota` 只给第一条，是给「只认单个字段」的老读法留的口径；`quotas` 是全量。
      ...(quotaHits.length ? { quota: quotaHits[0], quotas: quotaHits } : {}),
      /**
       * 服务器这边实际存着的份量。
       *
       * 给「我的 → 数据」点开的明细里并排对照「本机 / 服务器」用：以前页面只写一句
       * 「本机 + 服务器」，可服务器上到底收到了几条，手机这边根本看不见，同步失败或
       * 没传完时那句话就成了假话。这里只回**数字**（任务 / 打卡条数、积分、伙伴数），
       * 不把别人的数据带回来、也不需要新接口或权限——是这次 sync 落完增量之后 user
       * 上的真实长度。
       *
       * 注意：`user.points` 是扣分记录数组，积分数字看 `user.score`（手机算好传来、
       * 服务器原样存的那两个数，见 upsertUser / partnerView）。
       * 老客户端不读这个字段，多出来的键对它们无害
       * （这个字段只加了键，没改已有字段的契约）。
       */
      serverCopy: {
        tasks: (user.tasks || []).length,
        checkIns: (user.checkIns || []).length,
        pointsToday: Number.isFinite(user.score && user.score.today) ? user.score.today : 0,
        pointsTotal: Number.isFinite(user.score && user.score.total) ? user.score.total : 0,
        partners: (user.partners || []).length,
      },
      serverTime: nowIso(),
    }
  },

  /**
   * 前台轻量拉取：只回聊天 / 通知 / 待处理申请 / 我发出的申请。
   *
   * **回包绝对不带 partners**：伙伴视图（每人的任务、完成率、连续天数、积分）是流量大头，
   * 而 App 在前台每 5 秒拉一次，带上它是十几倍的流量。伙伴视图只在 `/api/sync` 里给；
   * 客户端进「消息」页时补一次完整 sync 来刷新。
   *
   * 只认通行证（[auth]）：poll 不登记、不写数据，所以**没有 sync 那套 legacy 分支**，
   * 也就不需要 `me` / 指纹 / 配额这些东西。老客户端不会调它，新客户端调老服务端只会拿到
   * 404，客户端把这一轮当成「没新消息」静默跳过（见客户端 `Net.poll` 的 KDoc）。
   *
   * 限流：走路由里那一道 `rateOk(ip)`（和 sync 同一个计数器，`RATE_LIMIT` = 600 次 / 60 秒 / IP）。
   * App 的请求量是：poll 12 次/分钟 + sync 最多 12 次/分钟（客户端两次 sync 之间至少隔 5 秒）
   * ≈ 24 次/分钟/设备，离 600 还有 25 倍余量，所以**没有为 poll 单独开一个额度**——
   * 单开等于把「同一 IP 的总请求量」这个真正的防线拆成两条互不相干的账。
   * 合租 / 同 NAT 下多台设备共用一个 IP 时，40 台设备同时在前台才会靠近上限。
   */
  poll(body) {
    const me = auth(body)
    const fan = collectFanout(me, sinceMsOf(body))
    // 只这七个字段：ok（路由加的）、token、chats、messages、requests、outgoing、serverTime。
    // **不要**在这里顺手加 partners / hashes / hasPw / hasPhone / phoneHash / apiVersion / quota(s)：
    // 客户端有一处 `mergePoll` 是按「只有这几样」写的，多给的东西不会被合并，白费流量。
    return {
      token: str(body.token, 128),
      ...fan,
      serverTime: nowIso(),
    }
  },

  /**
   * 登记一个**新身份**：服务器确认建好了，客户端才敢写本机。
   *
   * 为什么要有这个接口：以前靠第一次 `sync` 隐式建号 —— 服务器已经建好、响应却丢在路上
   * （超时 / 断网），客户端判定「没建成」就把本机账号摘掉，服务器上留下一个
   * **谁也删不掉**的孤儿身份（注销要密码，而本机已经没有这个人了）。
   *
   * 现在拆成两步：先这里拿通行证，**拿到了才写本机**；本机不写，服务器就不会有这个人。
   * 响应丢了也不怕：同一个身份码 + 同一个密码再调一次，服务器认得出是同一人，
   * 直接换发通行证（不会多建一个号，也不会回「已被登记」）。
   *
   * 幂等这一条是整件事的关键，不能省：客户端超时时它并不知道服务器建成了没有，
   * 唯一的自愈手段就是「拿同样的东西再问一次」。
   */
  register(body) {
    const me = body.me || {}
    const code = str(me.code, 8).toUpperCase()
    if (!CODE_RE.test(code)) throw new Error('身份码格式不对')
    const password = str(body.password, 128)
    const owner = Object.values(db.users).find((u) => u.code === code) || null
    /**
     * 和注销一样：改副本，写盘成功了才让副本生效。
     *
     * 反过来（先改内存再写盘）会出现「回了失败、内存里却已经有这个人」：
     * 客户端重试时撞上「已被登记」，而那具半成品还能凭身份码登录 —— 正是那类孤儿。
     */
    const prev = db
    db = JSON.parse(JSON.stringify(db))
    try {
      let user
      if (owner) {
        /**
         * 这个身份码已经有人登记过：
         * - 密码对得上 → 同一人的重试 / 换了台手机，换发通行证（单设备登录，旧的那张作废）；
         * - 对不上，或者这个号根本没设过密码 → 证明不了是本人，按「被别人占了」拒绝。
         *
         * 文案和 sync 里那句一模一样：不对陌生人区分「这个码不存在」和「密码错了」。
         */
        user = db.users[owner.id]
        if (!user.pw || !password || !verifyPassword(user.pw, password)) {
          throw new Error('这个身份码已经被别人登记了')
        }
      } else {
        // 新登记才判白名单（和 sync 同一处口径、同一句文案）
        if (!codeAllowed(code)) throw fail(ALLOW_NEW_MSG)
        /**
         * **新身份码只能建新账号，不能借别人的编号建**。
         *
         * 以前这里直接 `upsertUser(me)`，而它是按 `me.id` 取旧记录合并写回的：
         * 拿一个已有的用户编号（伙伴视图的 `id`、聊天里的 fromId 都带着它）+ 一个还没人用的
         * 新身份码 + 自己设的密码来调 `/api/register`，就会把那个账号整份合并覆盖
         * （任务 / 打卡 / 伙伴全继承），身份码和密码换成攻击者的，再领走一张通行证 —— 账号被接管。
         * 已有编号只能由本人凭「原身份码 + 密码」（下面 if 分支）或有效通行证（/api/sync）进入。
         */
        const wantId = str(me.id, 64)
        if (wantId && userById(wantId)) throw new Error('这个身份编号已经有账号了，请重新打开 App 再试')
        user = upsertUser(me)
      }
      const token = issueToken(user)
      user.lastSeen = nowIso()
      if (!flushNow()) {
        db = prev
        rebuildTokenIndex()
        throw fail('服务器暂时写不进磁盘，账号没有建成，稍后再试一次')
      }
      rebuildTokenIndex()
      return { token, id: user.id, existed: !!owner, apiVersion: API_VERSION }
    } catch (e) {
      if (db !== prev) {
        db = prev
        rebuildTokenIndex()
      }
      throw e
    }
  },

  /**
   * 恢复身份（换手机 / 重装后）：身份码 + 密码明文，或者手机号 + 密码明文。
   * 手机号这条路只在「这个身份关联过手机号」时可用；两种方式的密码是同一个（u.pw）。
   * 核对通过后发通行证，并把这份身份的任务、打卡整份带回；App 自己算的新散列也一并换上。
   */
  login(body, ip = '') {
    const phone = str(body.phone, 11)
    let u = null
    let label = '身份码'
    let input = ''
    if (phone) {
      if (!/^1\d{10}$/.test(phone)) throw new Error('手机号格式不对')
      u = Object.values(db.users).find((x) => x.phone === phone) || null
      label = '手机号'
      input = phone
    } else {
      const code = str(body.code, 8).toUpperCase()
      if (!CODE_RE.test(code)) throw new Error('身份码是 8 位字母或数字')
      u = Object.values(db.users).find((x) => x.code === code) || null
      input = code
    }
    /**
     * 身份白名单：查到了人、但这个人不在名单里 → 直接拒绝。
     *
     * 位置很关键：在**比对密码之前**。放在之后的话，「这台服务器开不开放」和
     * 「密码对不对」会混成一件事 —— 名单外的人输错密码会看到「密码不对」，
     * 于是他会一直以为是自己记错了密码，永远想不到是服务器不收这个身份。
     * 同 [ALLOW_ONLY_MSG] 一句，和 auth 那里完全一致。
     */
    if (u && !codeAllowed(u.code)) throw new Error(ALLOW_ONLY_MSG)
    // 明文密码提到两个「查无此人 / 没设密码」分支之前：这两条路也要算一遍散列，
    // 否则耗时差就是「这个号存不存在」的答案
    const pw = str(body.password, 128)
    // 失败计数按「找到的人 + 来源 IP」算（换一条路试也照样计数）；查无此人就按填进来的那个值算
    const failKey = u ? u.code : input
    const lockMsg = `试太多次了，${Math.round(LOGIN_LOCK_MS / 60000)} 分钟后再试`
    if (isLoginLocked(failKey, ip, u)) throw new Error(lockMsg)
    // 查无此人和密码不对回**同一句话**：否则这个接口就成了
    // 「某个手机号有没有在用 Well」的探针（手机号属个人信息，这个判断本身就是敏感信息）
    const wrongMsg = `这个${label}或密码不对`
    if (!u) {
      // 拿假散列真算一遍：把这条快路径的耗时拉到和「账号存在但密码错」同一量级
      verifyPassword(DUMMY_PW_HASH, pw)
      if (noteLoginFail(failKey, ip, u)) throw new Error(wrongMsg)
      throw new Error(lockMsg)
    }
    if (!u.pw) {
      // 没设过密码的老账号：**不能单独给它一句「这个号没设过密码」**，那等于告诉对方
      // 「这个身份存在，只是没锁门」。回同一句话；出路由客户端在登录页用静态提示说明
      // （「从没设过密码？回原来那台手机上设一个」），信息不丢。
      verifyPassword(DUMMY_PW_HASH, pw)
      // 失败计数也得照记：不计的话，这种账号连试十几次都不锁，
      // 「永远不锁」本身就又成了一个「这个号存在但没设密码」的判据
      if (noteLoginFail(failKey, ip, u)) throw new Error(wrongMsg)
      throw new Error(lockMsg)
    }
    if (!verifyPassword(u.pw, pw)) {
      if (noteLoginFail(failKey, ip, u)) throw new Error(wrongMsg)
      throw new Error(lockMsg)
    }
    clearLoginFails(failKey)
    // 客户端顺手带上它本地算的新散列（盐不同也能对上），只收"像个真的"那种；
    // 不合格就保留原值，不因为一个字段拒绝这次登录
    const fresh = strongEnoughHash(body.pw)
    if (fresh) {
      u.pw = fresh
    } else if (str(body.pw, 200) && DEBUG) {
      log(`[调试] login  收到不合格的密码散列，保留原值：${mask(u.code, 2)}`)
    }
    const token = issueToken(u)
    u.lastSeen = nowIso()
    // 登录成功 = 这台设备现在就是这个账号的常用出口，记为白名单
    if (ip) u.lastIp = ip
    save()
    return {
      token,
      profile: publicProfile(u),
      tasks: u.tasks || [],
      checkIns: u.checkIns || [],
      points: u.points || [],
      pointsSince: u.pointsSince || '',
      // 已删除打卡记录的墓碑：换手机恢复时带回去，客户端合并时把已删的那几条滤掉
      deletedCheckIns: Array.isArray(u.deletedCheckIns) ? u.deletedCheckIns : [],
      // 自定义打卡周期：换手机 / 重装恢复时把周期设置带回；没配置是 null / 空数组
      cycle: u.cycle ? cleanCycleConfig(u.cycle) : null,
      cycleHistory: Array.isArray(u.cycleHistory) ? cleanCycleHistory(u.cycleHistory) : [],
      share: shareOf(u.share),
      // 接口版本：登录成功也要回，否则「换了台手机登录」之后客户端拿不到版本，
      // 仍然会在老服务端上省略身份码（见 [API_VERSION]）
      apiVersion: API_VERSION,
      // /的过渡期回声：老客户端（没带 apiVersion 或 < 2）每轮都要看到 phone，
      // 否则它下一轮又会判定「服务器上没有」再传一次（同 sync 处的说明）
      ...((Number(body.apiVersion) || 0) < 2 && u.phone ? { phone: u.phone } : {}),
    }
  },

  /**
   * 申请加对方为伙伴。对方同意之前两人都看不到对方。
   * 如果对方刚好也向我发了申请，视为双方都愿意，直接互认。
   */
  requestPartner(body) {
    const me = auth(body)
    // 按发起人限流，放在 auth 之后：没通行证的请求在上一行就已经被挡掉了，
    // 不该给他们记额度（否则谁都能把某个人的额度耗光）。
    // 这个接口会如实告诉你「这个身份码 / 手机号有没有人用」，是唯一能被拿来枚举的入口；
    // 而「找不到这个人」这句不能改成「申请已发出」——输错号的人会以为发出去了，
    // 白等一场。所以只能压速度。
    if (!partnerRateOk(me.id)) throw new Error('加伙伴太频繁了，等一分钟再试')
    const target = findUser(body)
    if (target.id === me.id) throw new Error('这是你自己的身份码')
    if (isPartner(me, target.id)) throw new Error(`你和 ${target.nickname} 已经是伙伴了`)
    const pending = pendingBetween(me.id, target.id)
    // 这句也不能带对方昵称：和下面「申请回执」是同一个口径——**同意之前不给真名**。
    // 否则「申请一次 + 再申请一次」两步就能把号码换成名字。
    if (pending.some((r) => r.from === me.id)) throw new Error('已经发过申请了，等对方同意')
    const at = nowIso()
    if (pending.length > 0) {
      for (const r of pending) r.status = 'accepted'
      addPartnerBoth(me, target)
      save()
      // 已经是真伙伴了，昵称可以给（下面那一支不行）
      return { requested: true, accepted: true, nickname: target.nickname, partner: partnerView(target, me.id) }
    }
    db.requests.push({ id: randomBytes(8).toString('hex'), from: me.id, to: target.id, fromName: me.nickname, at, status: 'pending' })
    save()
    // **不回昵称**：统一口径是「昵称只在双方成为伙伴之后才下发」——加伙伴这个动作本身就是
    // 「我要把这个人拉进我的伙伴列表」，在对方同意之前，我这边没有任何界面非要知道他叫什么。
    // 回昵称等于「输一个号码，就能换一个真名」，配合枚举就是一份通讯录。
    // 同一个口径也体现在两处：重复申请那句报错、以及 sync 里的 outgoing（那两处同样不带昵称）。
    return { requested: true, accepted: false }
  },

  /** 处理别人发给我的申请：同意（双向成为伙伴）或拒绝（申请人收到一句通知） */
  respondRequest(body) {
    const me = auth(body)
    const req = db.requests.find((r) => r.id === str(body.requestId, 64))
    if (!req || req.status !== 'pending') throw new Error('这条申请已经处理过了')
    if (req.to !== me.id) throw new Error('这不是发给你的申请')
    const from = userById(req.from)
    if (!from) throw new Error('对方已经不在这个服务器上了')
    const at = nowIso()
    // 回执里能带 from.nickname，是因为**申请人的名字本来就是他自己送上门的**：
    // 他发申请的那一刻，`requests[].fromName` 就已经下发给我了（不同意就没人知道是谁要加我）。
    // 这跟「按号码去查别人叫什么」是两件事——后者才是要堵的方向。
    if (body.accept) {
      for (const r of pendingBetween(me.id, from.id)) r.status = 'accepted'
      addPartnerBoth(me, from)
      pushNotice(from.id, me.id, me.nickname, `${me.nickname} 同意了你的伙伴申请`)
      save()
      return { accepted: true, nickname: from.nickname, partner: partnerView(from, me.id) }
    }
    req.status = 'rejected'
    // **拒绝通知里不给拒绝者的真名**：申请人只要让目标点一下「拒绝」，就能把号码换成真名
    // ——这和「同意之前不下发昵称」是同一条口径。
    // 同意分支（上面那支）保持原样：那时双方已经是伙伴，给真名是对的。
    db.messages.push({ id: randomBytes(8).toString('hex'), kind: 'result', from: me.id, to: from.id, fromName: '对方', line: '', text: '对方没同意你的伙伴申请', at })
    save()
    return { accepted: false, nickname: from.nickname }
  },

  /** 解除伙伴关系：两边同时消失，对方会收到一句通知 */
  removePartner(body) {
    const me = auth(body)
    const other = userById(body.partnerId)
    if (!other) throw new Error('找不到这个伙伴')
    if (!isPartner(me, other.id)) throw new Error('你们本来就不是伙伴')
    removePartnerBoth(me, other)
    for (const r of pendingBetween(me.id, other.id)) r.status = 'rejected'
    pushNotice(other.id, me.id, me.nickname, `${me.nickname} 解除了和你的伙伴关系`)
    save()
    return { nickname: other.nickname }
  },

  /** 给伙伴发一句鼓励 / 夸奖 */
  urge(body) {
    const me = auth(body)
    const to = getUser(body.toId)
    if (!isPartner(me, to.id)) throw new Error('你们还不是伙伴')
    const kind = body.kind === 'praise' ? 'praise' : 'urge'
    const line = str(body.line, 200).trim()
    if (!line) throw new Error('内容是空的')
    const last = [...db.messages].reverse().find((m) => m.kind !== 'result' && m.from === me.id && m.to === to.id)
    if (last && Date.now() - new Date(last.at).getTime() < URGE_COOLDOWN_MS) throw new Error('刚发过一句，过一会儿再说')
    const at = nowIso()
    db.messages.push({ id: str(body.clientId, 64) || randomBytes(8).toString('hex'), kind, from: me.id, to: to.id, fromName: me.nickname, line, text: clip(body.text, 300), at })
    if (db.messages.length > MAX_MESSAGES) db.messages = db.messages.slice(-MAX_MESSAGES)
    save()
    return { at }
  },

  /** 和伙伴聊天 */
  chat(body) {
    const me = auth(body)
    const to = getUser(body.toId)
    if (!isPartner(me, to.id)) throw new Error('你们还不是伙伴')
    const text = clip(body.text, 200).trim()
    if (!text) throw new Error('内容是空的')
    const at = nowIso()
    const id = str(body.clientId, 64) || randomBytes(8).toString('hex')
    db.chats.push({ id, from: me.id, to: to.id, text, at })
    if (db.chats.length > MAX_CHATS) db.chats = db.chats.slice(-MAX_CHATS)
    save()
    return { id, at }
  },

  /**
   * App 里「问题反馈」提交的一段话。
   * 只有登录身份能发（token），服务器顺手记下是谁、什么版本、什么设备，方便对照。
   * 不往对方那儿推任何通知 —— 这是给开发者看的，不是社交消息。
   */
  feedback(body) {
    const me = auth(body)
    const text = clip(body.text, 2000).trim()
    if (!text) throw new Error('内容是空的')
    if (!db.feedback) db.feedback = []
    const at = nowIso()
    const id = randomBytes(8).toString('hex')
    db.feedback.push({
      id,
      // 只留身份编号：身份码和昵称属于个人信息，反馈里用不上，没必要存
      by: me.id,
      text,
      version: str(body.version, 40),
      platform: str(body.platform, 80),
      at,
    })
    if (db.feedback.length > MAX_FEEDBACK) db.feedback = db.feedback.slice(-MAX_FEEDBACK)
    save()
    return { id, at }
  },

  /* ---------- 图片 ---------- */

  /**
   * 上传一张图片（头像或任务配图）。
   *
   * 只认通行证；要求客户端生成 `id`（8~64 位字母数字下划线连字符）、`kind` = `task` / `avatar`、
   * `data` = JPG 的 Base64。单张 decoded 上限 [MAX_IMAGE_BYTES]、每账号总量上限 [MAX_USER_IMAGE_BYTES]。
   * 同一个编号只能属于同一个人（换图用新编号）；头像换掉时旧文件在 upsertUser 里清理，
   * 任务图片到期由 [pruneImages] 清理。
   */
  imageUpload(body) {
    pruneImages()
    const me = auth(body)
    const id = str(body.id, 64)
    if (!IMAGE_ID_RE.test(id)) throw new Error('图片编号格式不对')
    const kind = body.kind === 'avatar' ? 'avatar' : body.kind === 'task' ? 'task' : ''
    if (!kind) throw new Error('图片用途不对')
    const b64 = typeof body.data === 'string' ? body.data : ''
    if (!b64) throw new Error('图片内容为空')
    // 解码前先按长度挡一次：一个几十 MB 的字符串不该先解出来再判
    if (b64.length > Math.ceil((MAX_IMAGE_BYTES * 4) / 3) + 16) throw new Error('这张图片太大了（压缩后应不超过 300KB）')
    let buf = null
    try {
      buf = Buffer.from(b64, 'base64')
    } catch {
      buf = null
    }
    if (!buf || !buf.length) throw new Error('图片内容看不懂')
    if (buf.length > MAX_IMAGE_BYTES) throw new Error('这张图片太大了（压缩后应不超过 300KB）')
    // 只收 JPG：客户端本来就压成 JPG，这样这里不会变成任意文件（比如 html / 脚本）的寄存处
    if (!(buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff)) throw new Error('图片格式不支持，只收 JPG')
    if (!db.images) db.images = {}
    const prevRec = Object.prototype.hasOwnProperty.call(db.images, id) ? db.images[id] : null
    if (prevRec && prevRec.owner !== me.id) throw new Error('图片编号已被占用')
    let total = 0
    for (const [k, rec] of Object.entries(db.images)) {
      if (k === id || !rec || rec.owner !== me.id) continue
      total += Number(rec.size) || 0
    }
    if (total + buf.length > MAX_USER_IMAGE_BYTES) {
      throw new Error(`图片空间满了（每个账号最多 ${IMAGE_QUOTA_MB}MB，任务图片只保留最近 3 天）：先删掉一些再传`)
    }
    ensureImagesDir()
    const file = imageFile(id)
    const tmp = `${file}.tmp`
    try {
      writeFileSync(tmp, buf, { mode: 0o600 })
      renameSync(tmp, file)
    } catch {
      try {
        unlinkSync(tmp)
      } catch {
        /* 临时文件也没写出来 */
      }
      throw new Error('服务器保存图片失败，稍后再试')
    }
    const at = nowIso()
    db.images[id] = { owner: me.id, kind, at, size: buf.length }
    save()
    return { id, kind, size: buf.length, at }
  },

  /**
   * 取一张图片（Base64）。权限：
   * - 自己的图片：直接给（不管哪天的）；
   * - 伙伴：头像可以看（头像本来就对伙伴公开）；任务图只有在「是伙伴 + 对方允许我看任务
   *   + 那张图挂在对方**今天**的任务图片里」时才给。「对方今天」按
   *   **服务器时钟 + 对方登记的时区**算（partnerClockOf）—— 请求里的 today / tz
   *   一概不看，报昨天取昨天的图、报明天取明天的图都没用。不满足一律同一句「看不到这张图片」。
   */
  imageGet(body) {
    pruneImages()
    const me = auth(body)
    const id = str(body.id, 64)
    if (!IMAGE_ID_RE.test(id)) throw new Error('图片编号格式不对')
    if (!db.images) db.images = {}
    const rec = Object.prototype.hasOwnProperty.call(db.images, id) ? db.images[id] : null
    if (!rec) throw new Error('这张图片不存在或已经过期')
    if (rec.owner !== me.id) {
      const owner = userById(rec.owner)
      const today = owner ? partnerClockOf(owner).today : ''
      const inToday = (owner?.tasks || []).some(
        (t) =>
          t &&
          !t.archived &&
          t.dayImages &&
          typeof t.dayImages === 'object' &&
          Array.isArray(t.dayImages[today]) &&
          t.dayImages[today].includes(id),
      )
      const visible = !!owner && isPartner(owner, me.id) && (rec.kind === 'avatar'
        ? true
        : canViewTasks(owner, me.id) && inToday)
      if (!visible) throw new Error('看不到这张图片')
    }
    let buf = null
    try {
      buf = readFileSync(imageFile(id))
    } catch {
      buf = null
    }
    if (!buf || !buf.length) throw new Error('这张图片不存在或已经过期')
    return { id, data: buf.toString('base64'), at: rec.at }
  },

  /**
   * 删一张自己的图片（任务里移除 / 换头像后客户端顺手清理用；不删也能靠到期清理 / 换头像自动删）。
   * 幂等：本来就不存在也算成功。删头像时顺手把用户的 avatarImage 清掉，避免指向一个不存在的编号。
   */
  imageDelete(body) {
    const me = auth(body)
    const id = str(body.id, 64)
    if (!IMAGE_ID_RE.test(id)) throw new Error('图片编号格式不对')
    if (!db.images) db.images = {}
    const rec = Object.prototype.hasOwnProperty.call(db.images, id) ? db.images[id] : null
    if (rec && rec.owner !== me.id) throw new Error('只能删自己的图片')
    if (rec) {
      delete db.images[id]
      unlinkImageFile(id)
      if (str(me.avatarImage, 64) === id) me.avatarImage = ''
      for (const t of me.tasks || []) {
        const map = t && t.dayImages
        if (!map || typeof map !== 'object' || Array.isArray(map)) continue
        for (const day of Object.keys(map)) {
          if (!Array.isArray(map[day]) || !map[day].includes(id)) continue
          const rest = map[day].filter((x) => x !== id)
          if (rest.length) map[day] = rest
          else delete map[day]
        }
      }
      save()
    }
    return { deleted: true }
  },

  /**
   * 清空这个账号的内容。
   *
   * 「内容」= 任务、打卡、扣分、积分、聊天、通知、伙伴申请。
   * **保留**：身份码 / 昵称 / 手机号 / 密码散列 / 头像、通行证、伙伴关系、许可设置。
   * 理由：账户和伙伴是「人和人的关系」，不是这个账号干的活；清空是清活儿。
   *
   * 聊天和通知两边都删：只删自己这一半边，对方那边还留着我说的半句，看着像 bug。
   * 伙伴关系不动，所以清完还能互相看见（只是没有任务了）。
   */
  clear(body) {
    const me = auth(body)
    me.tasks = []
    me.checkIns = []
    me.points = []
    me.deletedCheckIns = []
    // 清空 = 清活儿：自定义打卡周期设置也属于任务侧内容（和客户端 clearAllData 一致）
    delete me.cycle
    me.cycleHistory = []
    me.tasksHash = ''
    me.checkInsHash = ''
    me.pointsHash = ''
    me.score = { today: 0, total: 0 }
    // 积分从今天重新算：清完还按几个月前的账扣分，用户会以为没清干净
    // 用服务器本地日期（与其它「今天」口径一致）；不要用 UTC 的 nowIso()，
    // 否则北京时间 0–8 点清空会把起算日写成昨天
    me.pointsSince = dayStr(new Date())
    db.chats = (db.chats || []).filter((c) => c.from !== me.id && c.to !== me.id)
    db.messages = (db.messages || []).filter((m) => m.from !== me.id && m.to !== me.id)
    db.requests = (db.requests || []).filter((r) => r.from !== me.id && r.to !== me.id)
    // 清空 = 清活儿：这个账号名下的任务图片一起删掉；头像属于身份资料，留着
    if (db.images) {
      for (const id of Object.keys(db.images)) {
        const rec = db.images[id]
        if (!rec || rec.owner !== me.id || rec.kind !== 'task') continue
        delete db.images[id]
        unlinkImageFile(id)
      }
    }
    save()
    return { cleared: true }
  },

  /**
   * 注销账号：把这个人从服务器上真正删掉（不是「清空内容」）。
   *
   * 要通行证 + 密码明文：注销不可恢复，必须确认是本人，不能只靠一台没锁屏的手机。
   * 删的东西：这个身份、他的通行证、所有伙伴关系里对他的引用、和别人的单独许可、
   * 双方的聊天与通知、还没处理的申请、他提交过的反馈。
   * 不动的：别人自己的任务和打卡（那是别人的数据）。
   *
   * 没设过密码的老账号无法在这里确认身份 → 先让他在原来那台手机上设一个密码。
   */
  deleteAccount(body) {
    const me = auth(body)
    if (!me.pw) throw new Error('这个账号没设过密码，没法确认是你。先在原来那台手机上设一个密码再来')
    const pw = str(body.password, 128)
    if (!verifyPassword(me.pw, pw)) throw new Error('密码不对')
    const id = me.id
    /**
     * 先复制一份库、改副本，写盘成功了才让副本生效。
     *
     * 以前是直接改内存再写盘：写盘失败时内存里已经删干净了，而这个请求回的是
     * 「账号还在，稍后再试一次」——从删完到失败返回之间那段时间，所有请求都以为
     * 这个人不存在（伙伴列表、聊天、申请全乱），而后台的重试定时器还会把这份坏内存写进磁盘。
     * 现在只有 flushNow() 成功才把新库换上去，失败就整份回滚，内存和磁盘始终一致。
     */
    const prev = db
    db = JSON.parse(JSON.stringify(db))
    for (const other of Object.values(db.users)) {
      if (other.id === id) continue
      other.partners = (other.partners || []).filter((x) => x !== id)
      if (other.share && other.share.partners) delete other.share.partners[id]
    }
    db.chats = (db.chats || []).filter((c) => c.from !== id && c.to !== id)
    db.messages = (db.messages || []).filter((m) => m.from !== id && m.to !== id)
    db.requests = (db.requests || []).filter((r) => r.from !== id && r.to !== id)
    db.feedback = (db.feedback || []).filter((f) => f.by !== id)
    // 这个账号名下的图片（头像 + 任务图）随注销一起删；文件要等写盘成功了再删
    const pendingImageFiles = ownedImageIds(id)
    if (db.images) for (const imgId of pendingImageFiles) delete db.images[imgId]
    delete db.users[id]
    // 注销不能只写内存：写不下去就得回失败，否则用户以为删了、重启又冒出来
    if (!flushNow()) {
      db = prev
      // 整份换过库，索引里那些指向旧对象的条目一律作废，重建
      rebuildTokenIndex()
      throw fail('服务器暂时写不进磁盘，账号还在，稍后再试一次')
    }
    rebuildTokenIndex()
    for (const imgId of pendingImageFiles) unlinkImageFile(imgId)
    save()
    return { deleted: true }
  },
}

/* ---------- HTTP ---------- */

const send = (res, code, obj, extra = {}) => {
  const body = JSON.stringify(obj)
  res.writeHead(code, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
    // 默认不加跨域头：只给 App 用的接口，不需要让任意网页来读
    ...(CORS_ORIGIN
      ? {
          'Access-Control-Allow-Origin': CORS_ORIGIN,
          'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
          'Access-Control-Allow-Headers': 'Content-Type',
        }
      : {}),
    // 413 那条要带 `Connection: close`（见 [readBody]），所以留一个口子
    ...extra,
  })
  res.end(body)
}

/** 回一段 HTML（只给 /admin 用）。和 [send] 一样默认 `Cache-Control: no-store` */
const sendHtml = (res, code, html, extra = {}) => {
  res.writeHead(code, {
    'Content-Type': 'text/html; charset=utf-8',
    'Cache-Control': 'no-store',
    // 这一页只给自己看，别让浏览器去猜类型、也别把带 key 的地址带进 Referer
    'X-Content-Type-Options': 'nosniff',
    'Referrer-Policy': 'no-referrer',
    // 页面里没有任何外部资源（没有 CDN、没有字体、没有图片）：CSP 直接按最紧的来，
    // 万一哪天某个昵称里塞了奇怪的标签，也不会有脚本能跑起来。
    // form-action 只对自己：管理页的口令表单要 POST 回 /admin 自己
    'Content-Security-Policy': "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'",
    ...extra,
  })
  res.end(html)
}

/* ---------- 只读管理页：GET /admin ---------- */

/**
 * 口令比对。**长度不等先返回 false**：`timingSafeEqual` 在两个 Buffer 长度不同时会抛
 * `RangeError`，不先判就变成「输错一位长度 → 500」，那是把一个 401 变成了一条错误日志。
 * 长度不等本身不敏感（口令长度本来就固定），所以先比长度不影响防时序。
 */
function adminKeyOk(given) {
  const a = Buffer.from(typeof given === 'string' ? given : '')
  const b = Buffer.from(ADMIN_KEY)
  if (!b.length || a.length !== b.length) return false
  return timingSafeEqual(a, b)
}

/**
 * 从管理页表单的请求体里取口令：认表单编码的 `key=…`，也认 JSON 的 `{"key":…}`
 * （命令行 curl 两种都好写）。认不出、不是字符串（数组 / 数字）一律当「没给口令」。
 */
function adminKeyFromBody(raw) {
  const text = String(raw || '').trim()
  if (!text) return ''
  try {
    const o = JSON.parse(text)
    const k = o && typeof o === 'object' ? o.key : null
    return typeof k === 'string' ? k : ''
  } catch {
    // 不是 JSON：按表单编码继续试
  }
  try {
    const k = new URLSearchParams(text).get('key')
    return typeof k === 'string' ? k : ''
  } catch {
    return ''
  }
}

/** 所有来自用户的字符串都必须过这一道（昵称是用户自己填的，可以带任何字符） */
const esc = (v) =>
  String(v).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&#39;')

/** 身份码打码：前 2 + 后 2，中间全是星（8 位正好 `AB****45`）。管理页永远不下发完整身份码 */
function maskCode(code) {
  const s = str(code, 8).toUpperCase()
  if (!s) return '—'
  if (s.length <= 4) return '*'.repeat(s.length)
  return `${s.slice(0, 2)}${'*'.repeat(s.length - 4)}${s.slice(-2)}`
}

/** 运行时长：`2 天 3 小时 5 分` / `3 小时 5 分` / `5 分 12 秒` / `12 秒` */
function uptimeText(seconds) {
  const s = Math.max(0, Math.floor(Number(seconds) || 0))
  const d = Math.floor(s / 86400)
  const h = Math.floor((s % 86400) / 3600)
  const m = Math.floor((s % 3600) / 60)
  if (d) return `${d} 天 ${h} 小时 ${m} 分`
  if (h) return `${h} 小时 ${m} 分`
  if (m) return `${m} 分 ${s % 60} 秒`
  return `${s} 秒`
}

/** 字节数说成人话 */
function sizeText(bytes) {
  const n = Number(bytes)
  if (!Number.isFinite(n) || n < 0) return '—'
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
  return `${(n / 1048576).toFixed(2)} MB`
}

/** 备份文件名 → `YYYY-MM-DD HH:MM:SS`（名字里就有时间，不用 stat） */
function backupTimeOf(name) {
  const m = /^data-(\d{4})(\d{2})(\d{2})-(\d{2})(\d{2})(\d{2})\.json$/.exec(String(name))
  return m ? `${m[1]}-${m[2]}-${m[3]} ${m[4]}:${m[5]}:${m[6]}` : '—'
}

/**
 * 生成管理页。
 *
 * `origin` 是**这个请求在外面看起来的地址**（见 [requestProto] / [requestHost]），
 * 只用来把「本页地址」写成绝对链接。为什么非要有这一行：公网部署时用户是通过
 * `https://域名/admin` 进来的，页面里如果只写相对路径，他复制不出来一个能发给自己的链接；
 * 而写死 http 又会在「只有 443 开着」的域名上点不通。
 *
 * **这里绝对不许出现的东西**（每一条都是真实会泄露的）：
 *  - `u.pw`（密码散列：拿到它就能离线爆破，而且格式里带迭代次数和盐）；
 *  - 手机号明文（管理页只需要知道「绑没绑」，不需要知道号码 —— 显示「有 / 无」就够）；
 *  - 任何通行证（`u.tokens`：那是别人登录态的全部凭据，贴一次截图等于把账号送人）；
 *  - 完整身份码（它是登录凭据的另一半，只显示前 2 + 后 2，够核对是谁就行）；
 *  - **管理口令本身**（口令已不进地址栏，但这条照旧成立：页面里写一遍只会让它更容易被截图带走）。
 * 用户自己填的昵称则**必须** HTML 转义后显示，否则一个叫 `<script>` 的人就能在这页上跑脚本。
 */
function adminHtml(origin = { proto: 'http', host: '' }) {
  const users = Object.values(db.users)
  const totalChats = (db.chats || []).length
  const totalMessages = (db.messages || []).length
  const pendingRequests = (db.requests || []).filter((r) => r.status === 'pending').length
  const totalFeedback = (db.feedback || []).length
  let dataBytes = 0
  try {
    dataBytes = statSync(DATA_FILE).size
  } catch {
    dataBytes = 0
  }
  // 新的在前：出问题时要看的是最近那几份
  const backups = backupFiles().reverse()

  const card = (label, value) => `<div class="card"><div class="k">${esc(label)}</div><div class="v">${esc(value)}</div></div>`
  const cards = [
    card('身份数', users.length),
    card('聊天条数', totalChats),
    card('消息条数', totalMessages),
    card('待处理申请', pendingRequests),
    card('反馈条数', totalFeedback),
    card('data.json 字节数', sizeText(dataBytes)),
    card('已运行时长', uptimeText(process.uptime())),
    card('备份份数', backups.length),
  ].join('')

  const userRows = users.length
    ? users
        .map((u) => {
          const total = u.score && Number.isFinite(u.score.total) ? u.score.total : 0
          return (
            '<tr>' +
            `<td>${esc(str(u.nickname, 30) || '我')}</td>` +
            `<td class="mono">${esc(maskCode(u.code))}</td>` +
            `<td>${u.phone ? '有' : '无'}</td>` +
            `<td class="n">${(u.tasks || []).length}</td>` +
            `<td class="n">${(u.checkIns || []).length}</td>` +
            `<td class="n">${esc(total)}</td>` +
            `<td class="n">${(u.partners || []).length}</td>` +
            `<td class="mono">${esc(str(u.lastSeen, 40) || '—')}</td>` +
            '</tr>'
          )
        })
        .join('')
    : '<tr><td colspan="8" class="empty">还没有人登记</td></tr>'

  const backupRows = backups.length
    ? backups
        .map((f) => {
          let bytes = -1
          try {
            bytes = statSync(join(BACKUP_DIR, f)).size
          } catch {
            bytes = -1
          }
          return `<tr><td class="mono">${esc(f)}</td><td class="n">${esc(sizeText(bytes))}</td><td class="mono">${esc(backupTimeOf(f))}</td></tr>`
        })
        .join('')
    : '<tr><td colspan="3" class="empty">还没有备份（DX_BACKUP=0 时一直会是空的）</td></tr>'

  return `<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex, nofollow">
<title>Well 服务器 · 只读概览</title>
<style>
  :root { color-scheme: light dark }
  body { margin: 0; padding: 24px; font: 14px/1.6 -apple-system, "Segoe UI", "Microsoft YaHei", sans-serif; background: #f6f7f9; color: #1f2430 }
  h1 { font-size: 18px; margin: 0 0 4px }
  h2 { font-size: 15px; margin: 28px 0 10px }
  .sub { color: #6b7280; font-size: 12px; margin: 0 0 18px }
  .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(150px, 1fr)); gap: 10px }
  .card { background: #fff; border: 1px solid #e5e7eb; border-radius: 10px; padding: 10px 12px }
  .k { font-size: 12px; color: #6b7280 }
  .v { font-size: 18px; font-weight: 600; margin-top: 2px }
  table { width: 100%; border-collapse: collapse; background: #fff; border: 1px solid #e5e7eb; border-radius: 10px; overflow: hidden }
  th, td { padding: 8px 10px; border-bottom: 1px solid #eef0f3; text-align: left; vertical-align: top }
  th { background: #f9fafb; font-size: 12px; color: #6b7280; font-weight: 600 }
  tr:last-child td { border-bottom: 0 }
  .mono { font-family: ui-monospace, Consolas, monospace; font-size: 12px }
  .n { text-align: right; font-variant-numeric: tabular-nums }
  .empty { text-align: center; color: #9ca3af; padding: 18px }
  .wrap { overflow-x: auto }
  @media (prefers-color-scheme: dark) {
    body { background: #14171c; color: #e5e7eb }
    .card, table { background: #1b1f26; border-color: #2b313a }
    th { background: #20252d; color: #9ca3af }
    th, td { border-color: #2b313a }
  }
</style>
</head>
<body>
<h1>Well 服务器 · 只读概览</h1>
<p class="sub">这一页只读：没有按钮、不接受任何修改。数据文件：${esc(DATA_FILE)}</p>
<p class="sub">本页地址：<span class="mono">${esc(`${origin.proto}://${origin.host}/admin`)}</span>（协议取自反向代理的 X-Forwarded-Proto；没有代理时按 http）</p>
<div class="grid">${cards}</div>
<h2>身份（${users.length} 个）</h2>
<div class="wrap">
<table>
<thead><tr><th>昵称</th><th>身份码</th><th>手机号</th><th class="n">任务</th><th class="n">打卡</th><th class="n">累计积分</th><th class="n">伙伴</th><th>最近活跃</th></tr></thead>
<tbody>${userRows}</tbody>
</table>
</div>
<h2>备份（${backups.length} 份，目录 ${esc(BACKUP_ON ? BACKUP_DIR : BACKUP_DIR + '（已关闭）')}）</h2>
<div class="wrap">
<table>
<thead><tr><th>文件名</th><th class="n">大小</th><th>时间</th></tr></thead>
<tbody>${backupRows}</tbody>
</table>
</div>
<p class="sub">服务器时间：${esc(`${ymdOf(new Date())} ${hmsOf(new Date())}`)} · 服务端版本 ${SERVER_VERSION} · 接口版本 ${API_VERSION}</p>
</body>
</html>`
}

/** GET /admin 不带口令时回的那一页：只有一个口令输入框，没有任何服务器数据 */
const ADMIN_LOGIN_HTML = `<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>Well 服务器 · 管理口令</title></head>
<body style="font: 14px/1.7 -apple-system, 'Segoe UI', 'Microsoft YaHei', sans-serif; padding: 32px; max-width: 620px">
<h1 style="font-size: 17px">Well 服务器 · 管理口令</h1>
<p style="color: #6b7280">这一页只读。输入管理口令后查看服务器概览与备份列表。</p>
<p style="color: #6b7280">口令是服务器启动时打印的那一串；没设 <code>DX_ADMIN_KEY</code> 时，也存在 data.json 同目录的 <code>admin-key.txt</code> 里。</p>
<form method="POST" action="/admin" style="margin-top: 16px">
  <input type="password" name="key" autofocus autocomplete="off" style="font: inherit; padding: 8px 10px; width: 60%; border: 1px solid #d1d5db; border-radius: 6px">
  <button type="submit" style="font: inherit; padding: 8px 16px; margin-left: 8px; border: 1px solid #d1d5db; border-radius: 6px; background: #f3f4f6; cursor: pointer">查看</button>
</form>
</body></html>`

/** 口令不对时回的那一页（401）。只说人话，不透露任何服务器信息，也不回显填了什么 */
const ADMIN_DENIED_HTML = `<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>需要管理口令</title></head>
<body style="font: 14px/1.7 -apple-system, 'Segoe UI', 'Microsoft YaHei', sans-serif; padding: 32px; max-width: 620px">
<h1 style="font-size: 17px">口令不对</h1>
<p><a href="/admin">回到输入页</a>重新输入管理口令。</p>
<p>口令是服务器启动时打印出来的那一串；没设 <code>DX_ADMIN_KEY</code> 的话，它也存在 data.json 同目录的 <code>admin-key.txt</code> 里。</p>
</body></html>`


/**
 * 读请求体。超限时的行为有两条，都是被真实场景逼出来的：
 *
 * **先回 413，不直接断连接**：不再 `req.destroy()`。直接 destroy 的话，客户端只看到连接被重置（ECONNRESET），
 * 连一句人话都收不到 —— App 那边把异常翻成「连不上服务器，看看数据线插着吗」，
 * 而真实原因是「记录太多」。更糟的是上限当时是 4MB，而 5 万条打卡就有 8.35MB：
 * 打卡超过约 2.39 万条的用户**永久同步失败**，配额通知（`quota`）也永远送不到。
 *
 * **立刻就回 413**：超限的那一刻立刻回，不等 `end`。等 end 的话，一个「报 30MB
 * Content-Length、写 26MB 就不结束」的客户端能让这条连接一直挂着（Node 默认
 * `requestTimeout` 是 300 秒），这期间还在被 `resume()` 读流。所以两个入口都立刻回：
 * `Content-Length` 声明就超了（连一个字节都不等），或者边读边数时越过上限。
 * 顺序不能反：先把响应写出去（`Connection: close`），再 `resume()` 把剩余数据读掉丢弃 ——
 * 但光是「写完 + resume」并不够（Node 在响应 `finish` 之后立刻 destroy，`resume()` 来不及读完，
 * 剩下的未读数据会让内核用 RST 收尾、把刚写出去的 413 一起吃掉）。所以这一处还要配 [lingerClose]，
 * 顺序仍然是「先回包、再读掉、最后才关」。
 * 反过来先断流，客户端只会看到 ECONNRESET，等于退回直接断连接的老毛病。
 *
 * **措辞按接口给**：`sync` 说「记录太多 → 先清理再同步」；登录 / 聊天 / 反馈 / 注销
 * 根本没有「记录」这个概念，对这些接口说「再同步」只会让人莫名其妙。
 */
/**
 * 413 之后**慢一点再关**（linger close）。
 *
 * 起因：自检里偶发 `TypeError: fetch failed / ECONNRESET`（`/api/sync` 撞 24MB 上限之后
 * 紧接着那一次 `/api/login`）。查下去不是客户端连接池的事，是服务端自己的老毛病：
 * `Connection: close` 让 Node 在响应一刷出去就 `socket.destroySoon()` —— 而这个时刻
 * 对端那 24MB 请求体才发出来 65KB（TCP 慢启动），内核接收队列里全是没读的数据。
 * 带着未读数据 `close()`，内核发的不是 FIN 而是 **RST**；RST 一到，对端内核会把还没被
 * 应用读走的那截响应一起丢掉。现场抓到的数据正好对上：
 *
 *   服务端 conn close: bytesRead=65348 bytesWritten=570 destroyed=true
 *   客户端同一个请求:  bytesRead=280（整句 413 有 570 字节）sawResponse=false → ECONNRESET
 *
 * 也就是「人话已经写出去了，却被自己这一下 RST 吃了」。
 * `req.resume()` 想干的就是把剩余数据读掉，但 Node 在响应 `finish`
 * 之后立刻 destroy，`resume()` 根本没机会把它读完。毛病一直在，
 * 只是撞上的概率跟微秒级的时序有关。
 *
 * 做法跟 nginx 的 `lingering_close`（2009 年就有）一样：回完包不立刻关，先把对端还在发的
 * 数据读掉丢走，撑过一小段时间窗再关。窗口里对端早把 413 读走了，之后收尾就算 RST 也无妨。
 * 时间为主（2000ms）、字节为辅（64MB 封顶），先到先关；请求体本来就已读完的不必等。
 *
 * **容量边界（给以后改限流的人）**：linger 期间一条超限连接最多再读 [LINGER_MAX_BYTES]
 * 且最多 [LINGER_MS]，也就是「一条连接最多多陪你耗 2 秒 / 多丢 64MB」。实际能同时挂起多少条，
 * 并不由这两个常数决定，而是由 `rateOk(ip)` 的每分钟额度兜着 —— 同一个 IP 发不出多少条超限
 * 请求，所以挂起数是有上限的，不需要额外的连接池。**若将来把限流放宽（或对 413 这条路径
 * 单独免限流），这里要一起看**：那两个常数就是那时唯一的护栏，别只改限流不改这里。
 * 2000ms 不往下调的理由：自检探针证明 200ms 就足够让响应完整到达，剩下的余量是留给慢链路
 * 的 —— 413 恰恰是最需要「用户看到一句人话」的那条路径，弱网下不能省。
 */
const LINGER_MS = 2000
const LINGER_MAX_BYTES = 64 * 1024 * 1024

/**
 * 把「响应刷完立刻 destroy」换成「先读掉对端还在发的数据，再 destroy」。
 *
 * Node 是在响应 `finish` 之后才调 `socket.destroySoon()` 的，而本函数在 `res.end()`
 * 之后、`finish` 之前同步调用，所以来得及临时接管这一次关闭：把原来的 `destroySoon`
 * 存起来，等 linger 结束再执行。只影响这一条连接，别的连接一概不碰。
 */
function lingerClose(req, res) {
  const sock = res.socket
  if (!sock || typeof sock.destroySoon !== 'function') return
  const destroySoon = sock.destroySoon
  let drained = 0
  let closed = false
  let timer = null
  /** 收尾：还原 `destroySoon`，交回给 Node（它 = end() + 刷完就 destroy） */
  const finish = () => {
    if (closed) return
    closed = true
    if (timer) clearTimeout(timer)
    req.removeListener('end', finish)
    sock.removeListener('close', finish)
    sock.destroySoon = destroySoon
    destroySoon.call(sock)
  }
  sock.destroySoon = () => {
    // 请求体已经读完：内核里没有未读数据，不会出 RST，照旧立刻关
    if (req.complete) return destroySoon.call(sock)
    timer = setTimeout(finish, LINGER_MS)
    req.on('data', (c) => {
      drained += c.length
      if (drained > LINGER_MAX_BYTES) finish() // 对端是水龙头：别陪它耗到超时
    })
    req.once('end', finish) // 对端把剩下的一次发完：立刻关
    sock.once('close', finish) // 对端先断了：走收尾（否则计时器白挂着）
    req.resume()
  }
}

const readBody = (req, res, limit = 4 * 1024 * 1024, name = '') =>
  new Promise((resolve, reject) => {
    const mb = Math.round(limit / 1024 / 1024)
    const tooBigMessage =
      name === 'sync'
        ? `这次的记录太多（超过 ${mb} MB），先清理一些再同步`
        : name === 'admin'
        ? '提交的内容太大了（管理口令没有这么长的），这次没处理'
        : `请求内容太大（超过 ${mb} MB），这次没处理`
    let size = 0
    let tooBig = false
    let settled = false
    const chunks = []
    const settle = (fn, value) => {
      if (settled) return
      settled = true
      fn(value)
    }
    /** 超限：先回包、再读掉剩余数据（顺序见上面的说明），最后让上层知道这次没处理 */
    const rejectTooBig = () => {
      tooBig = true
      chunks.length = 0
      send(res, 413, { ok: false, error: tooBigMessage }, { Connection: 'close' })
      lingerClose(req, res)
      req.resume()
      const err = new Error(tooBigMessage)
      err.code = 'BODY_TOO_LARGE'
      err.replied = true // 响应已经写出去了，上层别再发第二遍
      settle(reject, err)
    }
    // 读掉剩余数据的过程中对端可能直接断开（EPIPE / ECONNRESET），别让它变成未捕获异常
    req.on('error', (e) => settle(reject, e))
    /**
     * **声明就超了：一个字节都不用等**（关键一步）。
     * 只靠「边读边数」的话，一个报 30MB Content-Length、写 10MB 就停住的客户端
     * 永远走不到上限那一步，只能挂到 `requestTimeout`（60 秒）——客户端一直收不到人话。
     */
    const declared = Number(req.headers['content-length'])
    if (Number.isFinite(declared) && declared > limit) {
      rejectTooBig()
      return
    }
    req.on('data', (c) => {
      if (tooBig) return
      size += c.length
      if (size > limit) {
        rejectTooBig()
        return
      }
      chunks.push(c)
    })
    req.on('end', () => {
      if (tooBig) return // 超限那一刻就 reject 过了
      settle(resolve, Buffer.concat(chunks).toString('utf8'))
    })
    // 对端中途断开：不让这个 Promise 永远悬着（handler 里 await 它的函数就一直不结束）
    req.on('close', () => {
      if (tooBig) return
      const err = new Error('连接断了')
      err.code = 'BODY_ABORTED'
      err.replied = true
      settle(reject, err)
    })
  })

const server = http.createServer(async (req, res) => {
  const path = (req.url || '').split('?')[0]
  const ip = clientIp(req)
  try {
    if (req.method === 'OPTIONS') return send(res, 204, {})
    /**
     * 只读管理页，放在 OPTIONS 之后、/ping 之前。
     *
     * 走同一个 `rateOk(ip)`：这一页要扫全表（所有身份 + 全部备份 stat 一遍），
     * 不能留一条「每刷新一次就让服务器把所有人扫一遍」的不限流的路子
     * —— /ping 那一处就是这么处理的。
     *
     * 口令来源两条路：请求头 `x-admin-key`，或表单 POST 的请求体。
     * 口令**不进日志**（见下面只记「admin / 拒绝」），也不进 URL——
     * `?key=` 这条老路整体删除：地址里的口令会留在浏览器历史、反代的 access log，
     * 复制链接给别人时也顺手把钥匙带走了。老的 ?key= 链接现在只会得到表单页，不会放行。
     * 浏览器给不了自定义请求头，所以另开表单这条路：GET 不带口令回输入页，POST 核对后回概览页。
     */
    if (path === '/admin' && (req.method === 'GET' || req.method === 'POST')) {
      if (!rateOk(ip)) return send(res, 429, { ok: false, error: '请求太频繁了，稍等一下再试' })
      let given = ''
      let hasGiven = false
      const headerKey = req.headers['x-admin-key']
      // 同一个头出现多次时 Node 给的是数组，这里一律当「没给」处理（宁可拒绝，不要瞎猜）
      if (typeof headerKey === 'string' && headerKey.length) {
        given = headerKey
        hasGiven = true
      }
      if (!hasGiven && req.method === 'POST') {
        // 表单体只装一个口令（管理口令撑死几十字节），8KB 上限绰绰有余；超限按 413 走
        let raw = ''
        try {
          raw = (await readBody(req, res, 8 * 1024, 'admin')) || ''
        } catch (e) {
          if (e && e.code === 'BODY_TOO_LARGE') {
            if (e.replied) return
            return send(res, 413, { ok: false, error: e.message })
          }
          if (e && e.code === 'BODY_ABORTED') return
          raw = ''
        }
        given = adminKeyFromBody(raw)
        hasGiven = true
      }
      if (!hasGiven) {
        // 只是打开页面：回输入页，一个字节数据都不带
        return sendHtml(res, 200, ADMIN_LOGIN_HTML)
      }
      if (!adminKeyOk(given)) {
        log(`[${stamp()}] admin  拒绝${DEBUG ? '：口令不对' : ''}`)
        return sendHtml(res, 401, ADMIN_DENIED_HTML)
      }
      log(`[${stamp()}] admin`)
      // 协议按反代告诉我们的算（见 [requestProto]）：公网部署里「本页地址」写成 http 会点不通
      return sendHtml(res, 200, adminHtml({ proto: requestProto(req), host: requestHost(req) }))
    }
    if (req.method === 'GET' && (path === '/ping' || path === '/')) {
      // ping 也过限流，而且放在限流判断**之后**：以前它在限流之前就应答，
      // 等于留了一个免费、不计数、每次都写日志的探针。
      // 顺便不再回 users 计数——「这台服务器上有多少个身份」不用对外说。
      if (!rateOk(ip)) return send(res, 429, { ok: false, error: '请求太频繁了，稍等一下再试' })
      if (DEBUG) log(`[${stamp()}] ping`)
      return send(res, 200, { ok: true, name: 'well-server', version: SERVER_VERSION, time: nowIso() })
    }
    if (req.method !== 'POST' || !path.startsWith('/api/')) return send(res, 404, { ok: false, error: '没有这个接口' })
    if (!rateOk(ip)) {
      log(`[${stamp()}] ${path}  来自 ${ip} 的请求太频繁，先不接`)
      return send(res, 429, { ok: false, error: '请求太频繁了，稍等一下再试' })
    }
    const name = path.slice(5)
    const fn = api[name]
    if (!fn) return send(res, 404, { ok: false, error: '没有这个接口' })
    // 登录单独收紧：这个接口能被拿来枚举「哪些手机号在用」。
    // 放在这里而不是 login() 里面，是因为它要按来源 IP 算，而不是按账号算。
    if (name === 'login' && !loginRateOk(ip)) {
      log(`[${stamp()}] login  来自 ${ip} 的尝试太频繁，先不接`)
      return send(res, 429, { ok: false, error: '试得太频繁了，稍等一下再试' })
    }

    /**
     * 读包上限按接口给：
     * `/api/sync` 要一次装下「整套数据」——5 万条打卡 8.35MB + 5 千条任务约 1MB +
     * 5 万条扣分约 5MB ≈ 14MB，留到 24MB 才有余量（原来 4MB，2.39 万条打卡就撞上）。
     * 其它接口（登录、聊天、反馈、注销）本来只有几百字节到几 KB，保持 4MB。
     */
    const bodyLimit = name === 'sync' ? 24 * 1024 * 1024 : 4 * 1024 * 1024
    let body = {}
    try {
      body = JSON.parse((await readBody(req, res, bodyLimit, name)) || '{}')
    } catch (e) {
      // 「太大」要变成一句人能看懂的话，而不是一个被重置的连接（见 [readBody]）
      if (e && e.code === 'BODY_TOO_LARGE') {
        if (e.replied) return // 413 在超限那一刻就发出去了，这里只等剩余数据被读掉
        return send(res, 413, { ok: false, error: e.message })
      }
      // 对端已经断开，没有可以写回去的地方了
      if (e && e.code === 'BODY_ABORTED') return
      return send(res, 400, { ok: false, error: '请求内容不是合法的数据' })
    }
    const result = fn(body, ip)
    // 日志不写完整的身份码 / 昵称：日志会被分享、贴进工单，那等于泄露一批账号
    const who = name === 'sync' ? mask(body.me?.nickname, 1) : name === 'login' ? mask(body.code || body.phone, 2) : ''
    log(`[${stamp()}] ${name}  ${who}`)
    send(res, 200, { ok: true, ...result })
  } catch (e) {
    const msg = e && typeof e.message === 'string' ? e.message : '服务器出了点问题'
    // 默认**只记「拒绝」两个字，不打原因**：原因里常带对方的昵称
    // （「你和 张三 已经是伙伴了」），而日志会被截图、贴进工单、发给别人看——
    // 那等于泄露一批人的伙伴关系。排查问题设 DX_DEBUG=1 就照旧看得到全文。
    log(`[${stamp()}] ${path}  拒绝${DEBUG ? `：${msg}` : ''}`)
    send(res, 200, { ok: false, error: msg, ...(e && e.auth ? { auth: false } : {}), ...(e && e.kicked ? { kicked: true } : {}), ...(e && e.needFull ? { needFull: true } : {}) })
  }
})

/**
 * 启动时数一下还有多少账号用着 v1（djb2）弱散列。
 * 这种散列没有盐、算法弱，data.json 一旦泄露基本等于密码明文。
 * 登录一次就会自动升级成 v2（见 login 里的 strongEnoughHash），所以这里只提示、不动数据。
 */
function reportWeakHashes() {
  const weak = Object.values(db.users).filter((u) => typeof u.pw === 'string' && u.pw.startsWith('v1.')).length
  if (!weak) return
  log('')
  log(`  [提示] 还有 ${weak} 个账号在用老格式（v1）弱散列：data.json 一旦泄露，基本等于密码明文。`)
  log('  [提示] 这些账号各自在 App 里登录一次就会自动升级成 v2；也可以提前提醒本人改一次密码。')
}

/**
 * 收一个请求的超时。Node 默认 300 秒太长：一个「报了 Content-Length、
 * 却慢慢写」的连接能白白占住 5 分钟（QA 实测过）。超限的 413 现在会**立刻**回
 * （见 [readBody]），这条只兜「不超限但永远写不完」的情况。
 * `headersTimeout` 保持 Node 默认（60 秒，只发头不发体也关掉）。
 */
server.requestTimeout = 60_000

/**
 * 本机的非环回地址清单，启动时打印给部署者自己验证用（不再是「手机请填」的推荐值）。
 *
 * 只列 **IPv4、非环回** 的地址 —— 这是「这台机器在它所在网络里的那张脸」。
 * 一张网卡可能有多条，一台机器也可能有多张（有线 + 无线 + Docker/虚拟网卡），
 * 所以全列出来并标上网卡名，由部署者挑一条自己认识的 ——
 * 猜哪一条是「对的那个」在真实机器上几乎必错（虚拟机网卡经常排在最前）。
 *
 * `family` 在 Node 18.0–18.3 是数字 4，之后是字符串 'IPv4'，两种都认。
 */
function lanAddresses() {
  const out = []
  for (const [name, list] of Object.entries(networkInterfaces())) {
    for (const a of list || []) {
      if (a.family !== 'IPv4' && a.family !== 4) continue
      if (a.internal) continue
      out.push({ name, address: a.address })
    }
  }
  return out
}

/* ---------- 启动：先问一句、再校验、最后 listen ---------- */

/**
 * 启动前问一句对外域名。「部署者自己输入」这条兜底路径。
 *
 * 目的很窄：绝大多数人不会去读文档找环境变量，但**双击启动 / `./start.sh` 之后窗口里问一句**
 * 他是会答的。答了就把地址用起来（打印成「手机请填：…」并进入公网模式校验），
 * 直接回车就等于「先不填」—— 服务器照样起来，只是只能从本机验证（不再说「局域网」）。
 *
 * 五条硬约束（少一条就会变成「卡在启动界面不动」的经典事故）：
 *  1. **非 TTY 一律不问**：systemd / docker / 自检脚本的管道里 `process.stdin.isTTY` 是 undefined。
 *     这时候 readline 会一直等输入，服务**永远起不来**，而日志里一个字都没有。
 *  2. `DX_NO_ASK=1` 不问：有人在 TTY 里跑但不想被问（写脚本、做演示）。
 *  3. 已经设了 `DX_PUBLIC=1` 或 `DX_PUBLIC_URL` 不问：他要表达的都表达完了。
 *  4. **任何异常都只打一行提示，然后照常启动（只是没有域名）**：这一问只是「顺手帮你填一下」，
 *     不该有把服务器变成「起不来」的能力。
 *  5. `readline` 的 `close` 也要接住：终端被关掉 / 输入流 EOF 时不给回调，Promise 会永远悬着。
 *
 * 返回 `{ asked, answer }`；`answer` 已 trim。
 */
function askPublicUrl() {
  return new Promise((resolve) => {
    const skip = PUBLIC_MODE || !!PUBLIC_URL || process.env.DX_NO_ASK === '1' || !(process.stdin && process.stdin.isTTY)
    if (skip) {
      resolve({ asked: false, answer: '' })
      return
    }
    let rl = null
    let done = false
    const finish = (answer) => {
      if (done) return
      done = true
      try {
        if (rl) rl.close()
      } catch {
        /* 关不掉不影响继续启动 */
      }
      resolve({ asked: true, answer: String(answer || '').trim() })
    }
    try {
      rl = createInterface({ input: process.stdin, output: process.stdout })
      // Ctrl+C 停在问答里：当「回车」处理（照常启动）。不接住的话它会把进程直接杀掉，
      // 用户看到的就是「窗口一闪就没了」。
      rl.on('SIGINT', () => finish(''))
      rl.on('close', () => finish(''))
      rl.question('对外域名（有就填，如 https://well.example.com；直接回车 = 先不填，之后也能设）：', (a) => finish(a))
    } catch (e) {
      const code = (e && (e.code || e.message)) || '未知错误'
      log(`  [提示] 读不到「对外域名」这一问（${code}），照常启动（没有域名）。`)
      finish('')
    }
  })
}

/**
 * 启动打印。
 *
 * 「手机请填」这一行是用户**真正抄进 App** 的那一行，所以三种情况分开写、格式必须一眼能用：
 *  - 有 `DX_PUBLIC_URL`：**只打这一行**（服务器只有一个地址，不给第二个）；
 *  - 公网模式但没填地址：软件不知道域名，只能显眼地提醒「填你自己的 https 域名」；
 *  - 都没有：打「本机地址：」给部署者本机验证，再补一句怎么设域名。
 */
function onListening() {
  log('')
  log(`  ${SERVER_VERSION} · 服务器 已启动`)
  log(
    `  监听 ${HOST}:${PORT}` +
      (HOST === '127.0.0.1' ? '（只有本机能访问：云上 / 反向代理后面就该这样）' : '（已开始接受连接）'),
  )
  /**
   * 地址这一块：**一个服务器只有一个地址**。
   *
   * 产品里没有「局域网」这种部署形态，所以：
   *  - 设了 DX_PUBLIC_URL → 只打那一行「手机请填：」，**不再补第二个地址**
   *    （以前会在后面补一句「同一 WiFi 也可以填：http://192.168…」，那等于教用户走一条产品不支持的路径，
   *    而且在反向代理后面那条地址其实根本连不上）；
   *  - 没设 → 只打「本机地址：」，那是给**部署者自己**在本机验证用的，再补一句怎么设域名。
   *
   * 只听回环（`DX_HOST=127.0.0.1`）时网卡地址是连不上的，那种情况下不打「本机地址」（那是假话）。
   */
  const onAllInterfaces = HOST === '0.0.0.0' || HOST === '::' || HOST === ''
  /**
   * 没开公网模式、又监听着所有网卡时，把风险说得更显眼 ——
   * 这是最容易被忽略的默认状态：以为「我没设公网模式就是本机用」，其实同一网络里的
   * 任何设备都能直接访问明文的 8787（口令、通行证、聊天、任务、图片全在明文里）。
   */
  if (onAllInterfaces && !PUBLIC_MODE) {
    log(`  [注意] 没有设 DX_PUBLIC=1，且正在监听所有网卡（0.0.0.0）：同一网络里的设备可以直接访问明文的 :${PORT}。`)
    log('         只在反向代理后面用就设 DX_HOST=127.0.0.1（并设 DX_TRUST_PROXY=1）；')
    log('         要上公网就设 DX_PUBLIC=1 + DX_PUBLIC_URL=https://你的域名 + DX_ADMIN_KEY=<长口令>（见 README 第 6 章）。')
  }
  const lans = onAllInterfaces ? lanAddresses() : []
  if (PUBLIC_URL) {
    log(`  手机请填：${PUBLIC_URL}`)
  } else if (PUBLIC_MODE) {
    // 走到这里说明 enforcePublicMode 被绕过了（正常流程里公网模式必然已有 https 的 PUBLIC_URL）
    log('  [注意] 公网模式但没设 DX_PUBLIC_URL：手机请填你自己的域名（https://…）')
    log('         那个域名软件不知道，所以这里打不出来 —— 填进 App 的就是你反向代理 / 隧道用的那一个。')
  } else if (onAllInterfaces) {
    if (lans.length) {
      for (const a of lans) {
        log(`  本机地址：http://${a.address}:${PORT}   （网卡：${a.name}）`)
      }
    } else {
      log(`  本机地址：http://<本机 IP>:${PORT}（没找到可用网卡，确认网络已连接）`)
    }
    log('  要让别人也能用，设 DX_PUBLIC_URL=https://你的域名（见 README 第 6 章）')
  }
  log(`  数据文件：${DATA_FILE}`)
  log(`  已登记身份：${Object.keys(db.users).length} 个`)
  /**
   * 的运维三行：数据落在哪、备份在哪、日志在哪。
   * 「出问题时该去哪儿看」是这个版本要解决的第一个问题 —— 以前只有一行「数据文件」，
   * 用户根本不知道备份和日志在哪个目录。
   */
  log(
    `  备份目录：${
      BACKUP_ON
        ? `${BACKUP_DIR}（${BACKUP_INTERVAL_MS === 0 ? '每次写盘一份' : `每 ${BACKUP_INTERVAL_MS / 3_600_000} 小时一份`}，最多留 ${BACKUP_KEEP} 份）`
        : '已关闭（DX_BACKUP=0）'
    }`,
  )
  log(`  日志目录：${LOG_ON ? `${LOG_DIR}（server-YYYY-MM-DD.log，留 ${LOG_KEEP_DAYS} 天）` : '只打控制台（DX_LOG=0）'}`)
  /**
   * 白名单这一行公网模式下**换了口径**：原来那句只说了「名单外不允许登记」，
   * 公网部署的人最需要知道的其实是反过来的那句 ——**没设名单，谁都能登记**。
   */
  if (PUBLIC_MODE) {
    log('  公网模式：已确认走 HTTPS 反向代理')
    log(
      `  身份白名单：${
        ALLOW_CODES.size ? `${ALLOW_CODES.size} 个（名单外的新身份一律不允许登记）` : '未设置（任何人都能登记）'
      }`,
    )
    if (!ALLOW_CODES.size) {
      // 不阻断（有人就是要对朋友开放一台），但必须说出来：公网上的扫描器一天之内就会找到这里
      log('  [警告] 公网环境下没设 DX_ALLOW_CODES：任何人都能在这台服务器上登记一个新身份，把这里当他自己的后端用。')
    }
  } else if (ALLOW_CODES.size) {
    log(`  身份白名单：${ALLOW_CODES.size} 个身份码；名单外的新身份一律不允许登记`)
  }
  log(`  聊天清理：${CHAT_KEEP_DAYS > 0 ? `只保留最近 ${CHAT_KEEP_DAYS} 天的聊天和通知` : '已关闭（DX_CHAT_KEEP_DAYS=0）'}`)
  /**
   * 管理口令这一行**故意走 `console.log`，不走 [log]**：它是一把钥匙，而日志文件是要被
   * 打包、贴工单、发给别人看的东西（同上一条理由）。控制台那一份关掉窗口就没了，
   * 需要口令时还能从 `admin-key.txt` 或 `DX_ADMIN_KEY` 再拿。
   *
   * **公网模式下连口令一起不打印**：这一档已经强制要求显式设 `DX_ADMIN_KEY`，
   * 口令本来就在部署者手里；而公网部署的控制台输出会被 `docker logs` / journald / 云主机的
   * 「查看实例日志」长期留存，甚至被截进工单 —— 把钥匙主动写进去没有收益，只有风险。
   * 需要点进去时自己去拼地址。
   */
  {
    if (PUBLIC_MODE) {
      console.log('  管理口令：已设置（DX_ADMIN_KEY）')
      const base = PUBLIC_URL || `http://${lans[0]?.address || '127.0.0.1'}:${PORT}`
      console.log(`  管理页：${base}/admin（打开后输入 DX_ADMIN_KEY）`)
    } else {
      const adminHost = onAllInterfaces ? lans[0]?.address || '127.0.0.1' : HOST
      console.log(`  管理口令：${ADMIN_KEY}（打开 http://${adminHost}:${PORT}/admin 后输入）`)
    }
  }
  reportWeakHashes()
  if (DEBUG) log('  [调试] DX_DEBUG=1：拒绝日志会带上完整原因（默认只记「拒绝」）')
  log('')
  log('  关掉这个窗口 = 服务器停止。')
  if (PUBLIC_MODE) {
    log('  安全提示：公网这一侧必须走 HTTPS 反向代理 / 隧道；8787 不要直接开到公网（安全组只开 443，80 留给证书续期）。')
  } else {
    log('  安全提示：地址由部署服务器的人提供；对外访问必须走 HTTPS。')
  }
  log('')
}

/**
 * 真正开始接客（整段包成 async：要先问一句才轮到 listen）。
 *
 * **顺序不能动：先问 → 再校验 → 最后 listen。**
 * 校验必须在 listen 之前是硬要求：公网模式配错了（没口令 / 填了 http）要**起不来**，
 * 而不是「起来了但所有人都连不上」—— 后者用户只会以为是 App 或手机的问题。
 */
async function boot() {
  const asked = await askPublicUrl()
  if (asked.answer) {
    const parsed = normalizePublicUrl(asked.answer)
    if (!parsed.ok) {
      /**
       * 手输错了**不 exit**：重启一次服务器不该由一次手滑决定（环境变量填错是配置问题，
       * 手工敲一下是口误）。提示完照常启动（只是没有域名），用户随时可以重启再来。
       */
      log(`  [提示] 「${asked.answer}」${explainPublicUrl(parsed.why)}，没有采用。`)
      log('  [提示] 想用它就重启服务器，并把环境变量 DX_PUBLIC_URL 设成 https://你的域名。')
    } else {
      PUBLIC_URL = parsed.url
      // 手输了域名 = 他显然要在外网用：按公网模式走一遍同样的闸门（口令 / https / 真实来源 IP）
      PUBLIC_MODE = true
    }
  }
  enforcePublicMode()
  server.listen(PORT, HOST, onListening)
}

boot().catch((e) => {
  // 这里理论上进不来（[askPublicUrl] 吞掉了所有异常），但万一进来必须是「退出 + 说清楚」，
  // 而不是一个没有 log 的 unhandledRejection
  log(`[错误] 启动失败：${(e && e.stack) || e}`)
  process.exit(1)
})

/**
 * 收到「要停了」的信号：先把攒在 150 毫秒防抖窗口里的那次写盘立刻做掉，再退出。
 *
 * 为什么 SIGINT 和 SIGTERM 必须走同一段：`Ctrl+C` 和服务管理器的
 * `systemctl stop/restart` 语义上是一件事。以前只接了 SIGINT，`systemctl restart`
 * 发的 SIGTERM 直接把进程杀掉 —— 最后 150 毫秒内的改动（`save()` 排的定时器还没跑）
 * 就这么丢了。`data.json` 本身不会坏（写盘是「临时文件 + rename」），丢的是「刚改的那一下」。
 *
 * 写盘失败也照样退出，不在这里重试：服务停不下来比丢一次改动更糟，而 `flushNow()`
 * 已经把失败原因打进日志了（磁盘满 / 没权限这类问题，重试一万次也一样）。
 *
 * 先清掉定时器再写盘：不清的话，`exit` 之前那次 `attemptSave` 可能又写一遍，
 * 结果是「同一份数据写两次」，白折腾还可能覆盖掉 `flushNow` 之后的新状态。
 */
function shutdown(signal) {
  if (shuttingDown) return
  shuttingDown = true
  if (saveTimer) {
    clearTimeout(saveTimer)
    saveTimer = null
  }
  flushNow()
  log(`\n收到 ${signal}，数据已保存，服务器停止`)
  process.exit(0)
}

process.on('SIGINT', () => shutdown('SIGINT'))
// systemctl stop / restart 发的是 SIGTERM（上；少了它，重启会丢最后 150ms 的改动）
process.on('SIGTERM', () => shutdown('SIGTERM'))
