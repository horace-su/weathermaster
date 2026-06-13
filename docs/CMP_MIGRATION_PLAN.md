# WeatherMaster → Compose Multiplatform 迁移方案(iOS 优先)

> 目标:在保留现有 Android 版本持续可用的前提下,把 WeatherMaster 迁移到 Compose Multiplatform(CMP),**第一阶段交付 iOS**,Desktop / Web 留作后续。
>
> 现状基线:单 `:app` 模块,191 个 Kotlin 文件;57 个在 `feature/`;7 个 ViewModel;6 个 Retrofit API、5 个 JSON DTO 文件;6 个 Room DAO + 8 个 Entity;19 处 `@Inject`;`strings.xml` 135 条、33 个本地化语言目录;102 个 drawable(含 25 个位图);3 个 Lottie/JSON 动画在 `res/raw`。

---

## 0. 结论速览

可行性高。理由:架构已是干净的 `core / data / feature` 分层 + repository 接口 + provider 模式;ViewModel 用 `androidx.lifecycle`(已多平台);UI 全是 Compose + Material3 + Navigation Compose(均已多平台)。**绝大多数代码可以几乎原样进 `commonMain`**,平台差异收口在不到 10 个 `expect/actual` 点。

主要工作量集中在三处:
1. **依赖三件套替换**:Hilt→Koin、Retrofit/Gson→Ktor/kotlinx.serialization、SharedPreferences→multiplatform-settings。
2. **资源迁移**:135 条字符串 × 33 语言 + 90 个 drawable 引用,从 Android 资源体系迁到 CMP Resources(机械活,量大)。
3. **`commons-suncalc` 替代**:唯一没有现成 KMP 版的库,但消费点只有 `Astronomy.kt` 一处。

---

## ⚠️ 实测发现(2026-06 · AGP 9 阻断,已本地验证)

阶段 A 动手时实测确认:

1. **绿色基线已验证**:当前 Android 工程在本机 `./gradlew :app:compileDebugKotlin` **BUILD SUCCESSFUL**(Java 21 + Gradle 9.3.1 + AGP 9.1.1 + Kotlin 2.3.21 + compileSdk 36),工具链可用。
2. **AGP 9 禁止单模块 KMP**:把 `:app` 同时应用 `com.android.application` + `org.jetbrains.kotlin.multiplatform` 时,配置阶段直接失败:
   > `Cannot add extension with name 'kotlin', as there is an extension already registered with that name.`

   原因:AGP 9.0+ **内置 Kotlin 支持**,自己注册了 `kotlin` 扩展,与 KMP 插件的 `kotlin` 扩展冲突。这废掉了 AGP 8 时代"单模块既是 application 又是 multiplatform"的经典 CMP 写法。

3. **官方 AGP 9 的 KMP 架构 = 强制两模块**(见 §1):
   - `:androidApp` —— `com.android.application`,只放入口(Application/Activity/manifest/启动图标/主题)。**不应用 kotlin 插件**(AGP 9 内置)。
   - `:composeApp` —— `org.jetbrains.kotlin.multiplatform` + 新插件 **`com.android.kotlin.multiplatform.library`**(用 `androidLibrary {}` 而非 `android {}`),承载几乎全部代码 + res。
4. **连锁影响:Hilt 与结构改造被迫耦合**。代码一旦进入 `com.android.kotlin.multiplatform.library` 模块,**Hilt 的 Gradle 插件不再适用**(它只认 application/library,不认这个新插件)。因此 AGP 9 上 **DI 迁移(Hilt→Koin)无法像原计划留到 Phase B**——要么提前、要么与结构改造同步。

> 结论:原 §7 的"阶段 A = 单模块 KMP 化、保留 Hilt"在 AGP 9 上不成立。可选路线见文末 **§11 路线抉择**。

---

## 1. 目标工程结构

> ⚠️ 见上方实测发现:AGP 9 下**必须两模块**,以下结构已据此修正(原"单 `:composeApp` 模块"方案仅适用于 AGP 8)。

AGP 9 强制的两模块结构:

```
:androidApp/                          # com.android.application(薄入口)
  └ src/main/{AndroidManifest.xml, kotlin/MainActivity, Application}
  └ src/main/res/                     # 仅启动图标 / 启动主题等入口资源
:composeApp/                          # kotlin.multiplatform + com.android.kotlin.multiplatform.library
  └ src/commonMain/kotlin/            # core / data / feature + ViewModel(目标态)
  └ src/commonMain/composeResources/  # strings / drawable
  └ src/androidMain/kotlin/           # Android actual + 现阶段尚未下沉的代码
  └ src/iosMain/kotlin/               # iOS 入口 + actual(阶段 C)
```

> 旧方案备注(AGP 8 单模块):若改走 AGP 8,可单 `:composeApp` 模块同时应用 `com.android.application` + `kotlin.multiplatform`,Hilt 可暂留。见 §11 路线 B。

`:composeApp` 内部按目标态分源集:`commonMain`(core/data/feature + ViewModel + `composeResources/` 下的 strings/drawable)、`androidMain`(Android actual + 尚未下沉的代码)、`iosMain`(iOS 入口 + actual,阶段 C)。iOS target:`iosX64()` / `iosArm64()` / `iosSimulatorArm64()`,产出 `framework { baseName = "ComposeApp"; isStatic = true }`。

### 构建插件变化(AGP 9 两模块)

| 模块 | 应用插件 |
|---|---|
| `:androidApp` | `com.android.application` + `org.jetbrains.compose` + `org.jetbrains.kotlin.plugin.compose`(**不应用任何 kotlin android/multiplatform 插件**,AGP 9 内置) |
| `:composeApp` | `org.jetbrains.kotlin.multiplatform` + `com.android.kotlin.multiplatform.library` + `org.jetbrains.compose` + `org.jetbrains.kotlin.plugin.compose` + KSP(Room) |

其它变化:`com.google.dagger.hilt.android` 删除(换 Koin,见 §11);Room 保留但用 KMP 配置(§4);`GEO_NAMES_USERNAME` 改 BuildKonfig 或常量注入。`com.android.kotlin.multiplatform.library` 的版本号跟随 `agp`(同一坐标版本)。

---

## 2. 依赖替换表

| 领域 | 现状 | 替换为 | 说明 |
|---|---|---|---|
| DI | Hilt | **Koin**(`koin-core` + `koin-compose-viewmodel`) | `AppModule` 单文件 → Koin `module {}`;`@HiltViewModel`/`hiltViewModel()`(7 处)→ `koinViewModel()` |
| 网络 | Retrofit + converter-gson + okhttp-logging | **Ktor Client**(`ktor-client-core` + 各平台引擎 + `content-negotiation` + `kotlinx-serialization-json`) | 6 个 `@GET` 接口 → Ktor `HttpClient` 请求;`create()` 工厂模式正好封装替换 |
| 序列化 | Gson | **kotlinx.serialization** | 5 个 DTO 文件加 `@Serializable`,`@SerializedName`→`@SerialName` |
| 本地存储(KV) | `SharedPreferences`(`PreferencesHelper`) | **multiplatform-settings**(或 DataStore-KMP) | `PreferencesHelper` 接口几乎不变,只换实现 |
| 数据库 | Room 2.8.4 | **Room KMP**(首选,改动小)或 SQLDelight | 见 §4 |
| 图片 | Coil 2.7 | **Coil 3**(`coil-compose` + `coil-network-ktor3`) | Coil 3 原生支持 CMP/iOS |
| 日志 | `android.util.Log` | **Kermit** 或 expect/actual `log()` | |
| 天文 | `commons-suncalc`(JVM) | 见 §5 | 无 KMP 版 |
| Android target 引擎 | OkHttp | `ktor-client-okhttp` | |
| iOS target 引擎 | — | `ktor-client-darwin` | |

`materialKolor`(动态取色)、`reorderable`(拖拽)需确认其 CMP artifact:MaterialKolor 已有 multiplatform 版;`sh.calvin.reorderable` 已支持 CMP。`core-splashscreen` 是 Android 专属,iOS 用 LaunchScreen.storyboard。

---

## 3. `expect / actual` 清单(平台差异收口点)

以下是需要为 Android / iOS 各写一份实现的全部点。**清单越短迁移越可控——本项目实际只有这些**:

| # | 能力 | Android `actual` | iOS `actual` | 现有代码位置 |
|---|---|---|---|---|
| 1 | **设备定位** | `LocationManager`(现有逻辑直接搬) | `CLLocationManager`(CoreLocation) | `data/provider/DeviceLocationProvider.kt`(`GetDeviceLocation`) |
| 2 | **定位权限请求** | `ActivityResultContracts` | `CLLocationManager.requestWhenInUseAuthorization` | 同上(目前耦合在 Composable 里,需抽出) |
| 3 | **KV 存储初始化** | `getSharedPreferences` | `NSUserDefaults`(multiplatform-settings 自动) | `core/prefs/helper/PreferencesHelper.kt` |
| 4 | **日志** | `android.util.Log` | `NSLog` / `println` | 全局散落(用 Kermit 可免 expect) |
| 5 | **天文计算** | suncalc(JVM,可经 androidMain) | 移植算法或 iOS 实现 | `core/utils/weather/astronomy/Astronomy.kt` |
| 6 | **语言/Locale 切换** | `AppCompatDelegate.setApplicationLocales` | `NSLocale` / CMP `lyricist` 或 Compose locale API | `core/utils/locale/`、`feature/settings/language/` |
| 7 | **颜色解析** | `android.graphics.Color` / `toColorInt` | Compose `Color` 纯 Kotlin 解析 | `PreferencesHelper.getColor`、主题相关(3 处 `toColorInt`) |
| 8 | **应用入口** | `MainActivity`(`AppCompatActivity`) | `MainViewController` / `UIViewControllerRepresentable` | `MainActivity.kt` / `WatchMasterApplication.kt` |
| 9 | **构建常量** | `BuildConfig.GEO_NAMES_USERNAME` | BuildKonfig 生成 | `app/build.gradle.kts` |

> 注意:`#7` 颜色解析其实可以直接在 commonMain 用纯 Kotlin 解析 hex,免掉一个 expect。`#4` 用 Kermit 同理。真正不可避免的 expect/actual 是 **定位、定位权限、入口、天文** 这四类。

---

## 4. Room 多平台方案

**推荐:留在 Room 2.8.x(`androidx.room`)做本次迁移**,它已原生支持 KMP,是低成本路径,8 个 Entity / 6 个 DAO 基本不用改:

- `build.gradle.kts` 用 KMP 形态配置 `room { schemaDirectory(...) }`,KSP 对每个 target 各跑一次。
- `WeatherMasterDatabase` 需要一个 `expect fun getDatabaseBuilder(): RoomDatabase.Builder<...>`:
  - Android:`Room.databaseBuilder(context, ...)`
  - iOS:`Room.databaseBuilder<WeatherMasterDatabase>(dbFilePath)` + `BundledSQLiteDriver`
- 需加 `room-runtime` 2.8.4 + `sqlite-bundled` 2.6.2 驱动。
- 现有 `fallbackToDestructiveMigration(true)` 行为不变(schema 改动即清库,iOS 同理)。

**为什么不用 Room 3.0**:Room 3.0(2026-03 发布)是"真 KMP"版,也加了 wasm 支持,但属于 **breaking 大版本**:① 包名从 `androidx.room` 改为 `androidx.room3`;② 仅生成 Kotlin 代码;③ **所有 DAO 函数强制变为 `suspend`**——这意味着 6 个 DAO 的签名 + 所有调用方都要改。在一次本已很大的迁移里再叠加这层风险不划算。**建议把 Room 3.0 留作后续现代化项**,尤其当将来真要做 Web(wasm)时再升(那时 wasm 支持是刚需)。

**风险点**:KSP 对 iOS target 的编译时间较长。退路是 SQLDelight(但 8 个 Entity + 关系映射需重写,成本明显更高)。版本组合见 §10。

---

## 5. `commons-suncalc` 替代(唯一需动脑的库)

`Astronomy.kt` 用到 `SunTimes` / `MoonTimes` / `MoonIllumination`,仅此一处消费。三个选项:

1. **expect/actual + 算法移植到 commonMain(推荐)**:日出日落/月相算法是公开的天文公式(suncalc 本身是 MIT 实现的 Meeus 算法移植)。把所需的几个计算移植成纯 Kotlin 放 commonMain,iOS/Android 共用。工作量集中、可单测验证(与现有 suncalc 输出对拍)。
2. **expect/actual 分平台**:androidMain 继续用 suncalc(JVM),iosMain 找 Swift 天文库或自实现。会导致两端结果需对齐,反而更麻烦。
3. **临时方案**:PoC 阶段 iosMain 先返回 Android 已算好/服务端返回的日出日落(Open-Meteo 的 daily 已含 `sunrise`/`sunset`),月相用纯 Kotlin 小算法。

建议走 **选项 1**,并写一个 `commonTest` 对拍用例锁定数值。

---

## 6. 资源迁移(量最大的机械工作)

CMP Resources(`org.jetbrains.compose.resources`)统一管理:

- **字符串**:135 条 × 33 语言。把 `res/values*/strings.xml` 迁到 `commonMain/composeResources/values*/strings.xml`(CMP 兼容 Android XML 格式,**Crowdin 流程基本可沿用**,只改输出路径)。调用从 `context.getString(R.string.x)` / `stringResource(R.string.x)`(共 35+26 处)改为 `stringResource(Res.string.x)`。
- **关键改造**:`core/model/weather/Units.kt`、`WeatherCondition.kt`、`AirQualityLevel.kt`、`UvIndex.kt` 里的 `toName(context: Context)` 这类**在非 Composable / 非 UI 层取字符串**的函数,要重构——要么改成 `@Composable`(在 UI 层取),要么把"返回 `StringResource` key"和"解析成文本"分离。这是迁移中最需要小心的一类改动,涉及多个 block 组件。
- **drawable**:90 个引用 / 102 个文件(25 位图 + 矢量)迁到 `composeResources/drawable/`,引用改 `Res.drawable.x` / `painterResource(Res.drawable.x)`。
- **天气动画**:见 §6.1,已确认结论(好消息)。

---

### 6.1 天气动画(已确认 — 低风险)

`feature/main/ui/weatherAnimations/` 实际用的是 **纯 Compose Canvas 自绘动画**,不是 Lottie:

- 6 个 Canvas:`SunCanvas` / `StarsCanvas` / `RainCanvas` / `SnowCanvas` / `OvercastCanvas` / `FogHazeCanvas`,由 `WeatherAnimations.kt` 按 `WeatherCondition` 分发。
- 仅依赖 `androidx.compose.animation.core`(`rememberInfiniteTransition`/`Animatable`/`withFrameNanos` 等)+ `androidx.compose.foundation.Canvas` + `compose.ui.graphics`。**零 `android.*`/`java.*` 平台 API**,可直接进 commonMain。

唯三个需要机械替换的点(都已被 §2/§6 覆盖,这里精确到行):

1. **`ImageBitmap.imageResource(R.drawable.…)`** —— Android 专属资源 API,用于加载云朵位图。出现在:
   - `SunCanvas.kt:53-54`(`animation_cloudy_1`、`animation_cloudy_3`)
   - `OvercastCanvas.kt:30-34`(`animation_cloudy_1/2/9/6/8`)
   - `StarsCanvas.kt:64-65`(`animation_cloudy_1`、`animation_cloudy_3`)

   → 改为 CMP 的 `imageResource(Res.drawable.animation_cloudy_x)`(`org.jetbrains.compose.resources`)。这些云朵 drawable 随 §6 的 drawable 迁移一起进 `composeResources/`。
2. **`@Preview`** —— `androidx.compose.ui.tooling.preview.Preview`(Android tooling)出现在 5 个 Canvas 文件,需换成 CMP 的 `org.jetbrains.compose.ui.tooling.preview.Preview`。这是全仓库通用的机械替换。
3. `LocalWindowInfo`(`compose.ui.platform`)是多平台安全的,无需改动。

**额外收获 — 死资源可清理**:`res/raw/` 下的 3 个 Lottie JSON(`clear.json`、`clear_background_night.json`、`showers_rain_foreground.json`)是合法的 Lottie 动画文件,但**全仓库无任何代码/XML 引用,且没有引入任何 Lottie 依赖**——它们是早期设计遗留的孤儿资源。迁移时可直接删除,**无需引入 `compottie` 之类的 CMP Lottie 方案**。

> 净结论:动画这块从"未知风险项"降级为"低风险机械活",并不需要任何额外的动画库。

## 7. 分阶段路线(每阶段保持 Android 可编译/可发布)

### 阶段 A — KMP 骨架(只开 Android target)
- `:app` 转 `:composeApp`,加 Kotlin Multiplatform + JetBrains Compose 插件,只配 android target。
- 目标:**编译通过、Android 版行为不变**。此时还没有任何 iOS 代码。
- 验收:`./gradlew :composeApp:assembleDebug` 通过,App 跑起来与现状一致。

### 阶段 B — 解耦(逐个替换,仍只 Android)
按"风险低→高 / 依赖少→多"顺序,每步独立提交:
1. 日志 → Kermit;颜色解析 → 纯 Kotlin。
2. DI:Hilt → Koin(19 处 `@Inject` + `AppModule` + 7 个 ViewModel)。
3. KV:`PreferencesHelper` 换 multiplatform-settings。
4. 网络:Retrofit/Gson → Ktor/kotlinx.serialization(6 API + 5 DTO)。
5. 图片:Coil 2 → Coil 3。
6. 资源:strings + drawable 迁 composeResources;重构 `toName(context)` 系列。
7. 天文:suncalc 算法移植到 commonMain(§5)。
8. 把已解耦代码从 androidMain 物理移动到 commonMain。
- 验收:每步 Android 编译+冒烟通过;全部完成后 commonMain 占比应 >85%。

### 阶段 C — 开 iOS target
- 加 `iosArm64/iosSimulatorArm64/iosX64` + framework 配置 + `iosApp` Xcode 工程。
- 写 iOS 端 `actual`:定位(CoreLocation)、权限、入口(`MainViewController`)、Room iOS 驱动、BuildKonfig。
- 处理 iOS 特有:`Info.plist` 定位权限说明、LaunchScreen、字体、安全区 inset。
- 验收:iOS 模拟器跑通主流程(搜索城市 → 拉天气 → 看预报 → 切换源/单位 → 定位)。

### 阶段 D — 打磨 & 发布准备(iOS)
- **以 simulator 为主**回归:定位/权限边界、暗黑模式、动态字体、多语言、网络异常回退缓存路径。
- 真机验证用**免费 Apple ID 的 personal team 签名**(无需付费开发者账号;限制:provisioning profile 7 天过期、不能 TestFlight/上架)。
- ⚠️ **TestFlight / App Store 上架需付费开发者账号($99/年),当前不具备** → 阶段 D 的发布环节暂缓,本路线只交付到"simulator + 个人真机可运行验证"。CI 可先只跑 simulator 构建与测试。

> Desktop / Web 在阶段 C 之后才考虑。Web(Wasm)需额外评估:Room 在 wasm 无直接支持(需换 IndexedDB 方案)、定位走浏览器 API,风险最高,建议最后做。

---

## 8. 主要风险与缓解

| 风险 | 缓解 |
|---|---|
| Compose/Material3 用的是 **alpha** 版(`material3 1.5.0-alpha18`、`composeBom 2026.04.01`),与 JetBrains CMP 版本对齐可能冲突 | ✅ 已定版本矩阵(§10):**Kotlin 2.3.21 可保留**,改用 CMP 1.11.1 自带的**稳定 Material3**。需核对当前用到的 Material3 expressive/alpha API 在 CMP 1.11.1 中是否可用,个别处可能要调整(见 §10 备注) |
| `toName(Context)` 在领域层取字符串,渗透到多个 block | 阶段 B-6 专门处理,改为 UI 层取或返回 resource key |
| Room KMP 在 iOS 的 KSP 编译时间 / alpha 兼容 | 锁版本;退路 SQLDelight |
| ~~Lottie/raw 动画方案未知~~ | ✅ 已查实:纯 Compose Canvas,无 Lottie 依赖,可直接进 commonMain(§6.1) |
| iOS 团队/经验缺口 | 阶段 C 前确认是否有 iOS 真机调试与签名能力 |
| Crowdin 路径变更影响翻译协作 | 迁移时同步更新 `crowdin.yml` 的 source/translation 路径 |

---

## 9. 待确认事项(开工前)

1. ~~动画方案~~ ✅ 已查实(§6.1),无悬念。
2. ~~iOS 真机 / 账号能力~~ ✅ 已确认:有真机但**优先 simulator、无付费开发者账号** → 交付到"simulator + 个人真机验证",上架/TestFlight 暂缓(见阶段 D)。
3. ~~Compose 版本~~ ✅ 已定矩阵(§10):**保留 Kotlin 2.3.21,Material3 改用 CMP 1.11.1 稳定线**。唯一待核:当前用到的 Material3 expressive/alpha API 在 CMP 1.11.1 是否齐备。
4. 迁移期间 Android 是否需要持续发版?(影响是用长期分支还是主干渐进迁移——建议主干渐进,见阶段 A/B 的"保持可编译"原则)

---

## 10. 版本矩阵(已调研 · 2026-06)

> 调研基准日 2026-06。目标:稳定可用、改动可控。**核心决策:Kotlin 2.3.21 原样保留**——CMP 1.11.x 支持 Kotlin 2.3.x(native/web target 推荐 ≥ 2.3.10,项目的 2.3.21 满足),所以不存在为 CMP 而降 Kotlin 的问题。"Compose 降级"实际只发生在 **Material3**:从 androidx 的 `1.5.0-alpha18` 换成 CMP 1.11.1 自带的稳定 Material3。

### 10.1 核心平台版本

| 组件 | 现状 | 目标版本 | 说明 |
|---|---|---|---|
| Kotlin | 2.3.21 | **保留 2.3.21** | CMP 1.11.x 兼容 Kotlin 2.3;native target 要求 ≥ 2.3.10,已满足 |
| Compose Multiplatform | (纯 androidx) | **1.11.1**(= Jetpack Compose 1.11.2) | 当前最新稳定;引入 JetBrains `org.jetbrains.compose` Gradle 插件 |
| Compose 编译器 | 随 Kotlin | 随 Kotlin 2.3.21 | 自 Kotlin 2.0 起 Compose 编译器并入 Kotlin,版本自动对齐,无需手动指定 |
| Material3 | `androidx.compose.material3:material3 1.5.0-alpha18` | **CMP 自带 `compose.material3`(随 1.11.1)** | 从 alpha 线 → CMP 稳定线;`compose.material3` 来自 JetBrains 插件依赖块 |
| AGP | 9.1.1 | 保留 9.x | 作为 KMP 的 android target;Kotlin 2.3 + AGP 8/9 组合注意 `androidTarget` 弃用提示(可用 `android {}` 块规避) |
| Gradle | wrapper 现值 | ≥ 8.x(与 AGP 9 / CMP 1.11 匹配即可) | 升级 wrapper 时一并验证 |

### 10.2 库替换版本

| 用途 | 库(artifact) | 目标版本 | 备注 |
|---|---|---|---|
| DI | `io.insert-koin:koin-core` / `koin-compose` / `koin-compose-viewmodel` | **4.2.x**(如 4.2.1) | 替换 Hilt;`koinViewModel()` 替换 `hiltViewModel()`(7 处) |
| 网络 | `io.ktor:ktor-client-core` | **3.5.x** | 替换 Retrofit |
| ↳ Android 引擎 | `io.ktor:ktor-client-okhttp` | 3.5.x | androidMain |
| ↳ iOS 引擎 | `io.ktor:ktor-client-darwin` | 3.5.x | iosMain |
| ↳ 内容协商 | `io.ktor:ktor-client-content-negotiation` + `ktor-serialization-kotlinx-json` | 3.5.x | 配合序列化 |
| 序列化 | `org.jetbrains.kotlinx:kotlinx-serialization-json` | **1.8.x**(如 1.8.1) | 替换 Gson;插件 `kotlin("plugin.serialization")` 版本随 Kotlin |
| 数据库 | `androidx.room:room-runtime` + `room-compiler`(KSP) | **2.8.4**(留在 2.8.x,见 §4) | 不上 Room 3.0 |
| ↳ SQLite 驱动 | `androidx.sqlite:sqlite-bundled` | **2.6.2** | iOS/桌面用 bundled 驱动 |
| KV 存储 | `com.russhwolf:multiplatform-settings`(+ `-no-arg`) | **1.3.x** | 替换 `PreferencesHelper`;或改用 DataStore-KMP(二选一) |
| 图片 | `io.coil-kt.coil3:coil-compose` + `coil-network-ktor3` | **3.5.0** | 替换 Coil 2;ktor3 网络模块对齐 Ktor 3.5 |
| 日志 | `co.touchlab:kermit` | **2.x** | 替换 `android.util.Log`,免去一个 expect/actual |
| 构建常量 | `com.codingfeline.buildkonfig` | 最新 | 注入 `GEO_NAMES_USERNAME`,替换 `BuildConfig` |
| 动态取色 | `com.materialkolor:material-kolor` | 升至其 CMP/multiplatform artifact(≥ 现用 4.1.1 的 KMP 版) | 已有多平台支持,核对 artifact 坐标 |
| 拖拽排序 | `sh.calvin.reorderable:reorderable` | 现用 3.1.0(已支持 CMP) | 核对其声明的 CMP/Kotlin 兼容区间 |
| KSP | `com.google.devtools.ksp`(plugin) | 与 Kotlin 2.3.21 对应的 KSP 版本 | Room/部分库编译期需要;版本须严格跟 Kotlin 走 |

### 10.3 仍需开工时实测确认的点(版本相关)

1. **Material3 API 齐备性**:项目用了 `ThemeVariantType.EXPRESSIVE` 等,需确认 CMP 1.11.1 的 `compose.material3`(及 `material3-expressive`,若已拆分)是否提供等价 API;个别 alpha 专属 API 可能要替换写法。
2. **MaterialKolor / reorderable 的精确 CMP 坐标与兼容区间**:两者都已支持 CMP,但要锁定与 Kotlin 2.3.21 / CMP 1.11.1 兼容的具体版本。
3. **multiplatform-settings vs DataStore-KMP 二选一**:settings 迁移成本最低(接口贴合现有 `PreferencesHelper`);若希望与 Android 生态一致、需要 Flow 观察,可选 DataStore-KMP。建议先用 multiplatform-settings。
4. **KSP 版本严格对齐 Kotlin 2.3.21**:KSP 与 Kotlin 强绑定,选错会直接编译失败;以 KSP 官方 release 表对 2.3.21 的条目为准。

### 来源

- [Compose Multiplatform 与 Kotlin 兼容/版本(JetBrains 文档)](https://kotlinlang.org/docs/multiplatform/compose-compatibility-and-versioning.html)
- [What's new in Compose Multiplatform 1.11.1](https://kotlinlang.org/docs/multiplatform/whats-new-compose-111.html)
- [Compose Multiplatform 1.11.0 发布(Kotlin Blog)](https://blog.jetbrains.com/kotlin/2026/05/compose-multiplatform-1-11-0/)
- [Room KMP 设置(Android Developers)](https://developer.android.com/kotlin/multiplatform/room)
- [Room 3.0 — Modernizing Room(Android Developers Blog)](https://android-developers.googleblog.com/2026/03/room-30-modernizing-room.html)
- [Coil 3 升级指南](https://coil-kt.github.io/coil/upgrading_to_coil3/) · [coil3 Maven](https://mvnrepository.com/artifact/io.coil-kt.coil3)
- [Kotlin Multiplatform 兼容性指南](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html)

---

## 11. 路线抉择(阶段 A 受 AGP 9 阻断后新增)

AGP 9 把"KMP 结构化"和"DI 去 Hilt"绑在了一起。三条可行路线:

### 路线 A — AGP 9 两模块 + 同步迁移 Koin(一步到位)
- 建 `:androidApp`(薄入口)+ `:composeApp`(`com.android.kotlin.multiplatform.library`),代码移入 composeApp,**同时** Hilt→Koin。
- 优点:直达目标态,无返工。缺点:单次改动最大、风险集中(结构 + DI + KSP/Room 在新插件下的行为一起验证)。

### 路线 B — 先降到 AGP 8,单模块就地 KMP 化(贴近原阶段 A)
- 临时把 AGP 9.1.1 降到最新 8.x,单 `:composeApp` 同时 `com.android.application` + `kotlin.multiplatform`,**保留 Hilt**,先证明 KMP 骨架在 Android 编过。
- 优点:最贴近"只动一个变量"的初衷,Hilt 不动。缺点:① AGP 降级本身有成本(`compileSdk { release(36){} }` 等 AGP 9 DSL 要改回 `compileSdk = 36`);② 将来升回 AGP 9 时仍要做两模块拆分 + 去 Hilt,等于这步是过渡。

### 路线 C — 先在纯 Android 上把 Hilt→Koin 做掉,再上 AGP 9 两模块(推荐)
- **第 1 步**:不碰 KMP,仍是单模块 Android(AGP 9.1.1,保持可编译/可发版),把 Hilt 换成 Koin。这是纯 Android 重构,风险可控、随时绿。
- **第 2 步**:Hilt 障碍消失后,再做 AGP 9 两模块拆分(`:androidApp` + `:composeApp`),此时无 DI 纠缠,结构改造干净。
- 优点:把两个高风险变更(DI、结构)解耦,每步都保持绿色;最符合"渐进、可回退"原则。缺点:总步数多一步,但每步都小。

**推荐路线 C**:先做 DI(Hilt→Koin,纯 Android),再做 AGP 9 两模块拆分。这样 §7 的阶段顺序调整为 B(解耦)→ A(结构)→ C(iOS)。

### 进度(路线 C)

- ✅ **第 1 步:Hilt → Koin(纯 Android,单模块,AGP 9)已完成并验证**(2026-06)。
  - 改动:33 文件,净 −114 行(`AppModule` 由 Hilt `@Module/@Provides` 改为 Koin `module{}` 构造器 DSL;7 个 ViewModel 去 `@HiltViewModel`、`hiltViewModel()`→`koinViewModel()`;12 个 `@Inject` 类去注解;`Application` 改 `startKoin`;`MainActivity` 去 `@AndroidEntryPoint`、`by viewModels()`→Koin `by viewModel()`)。
  - 依赖:移除 `com.google.dagger.hilt.android` + `hilt-*` + `hilt-navigation-compose`;新增 `koin-android` / `koin-androidx-compose` / `koin-test`(=4.0.4)。Room/KSP 保留不变。
  - 验证:`:app:compileDebugKotlin` ✅、`:app:assembleDebug` ✅(产出 21M APK)、`AppModuleTest` 的 Koin `verify()` ✅(DI 图静态全解析,1 test/0 fail)。**运行期启动验证待用户在 simulator/真机上跑**(本机无 AVD)。
- ⏭️ **第 2 步:AGP 9 两模块拆分**(`:androidApp` + `:composeApp` with `com.android.kotlin.multiplatform.library`)——下一步,此时已无 Hilt 纠缠。
