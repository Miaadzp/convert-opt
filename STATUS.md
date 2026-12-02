# STATUS.md — وضعیت واقعی پروژه

- مخزن: `Miaadzp/convert-opt`
- شاخه: `lewis`
- مرجع نیازمندی: `Claud.md`
- آخرین به‌روزرسانی: 2026-12-02 — طراحی مرحله 5-B1

## خلاصه وضعیت

| بخش | وضعیت | شواهد |
|---|---|---|
| دریافت تب رصد صف | حفظ شده؛ آزمون رگرسیون کامل در انتظار | `MarketDataReceiver` از هماهنگ‌کننده استفاده می‌کند؛ منطق `QueueLogic` و پردازش `MonitorDataStore` تغییر نکرده‌اند. |
| دریافت هم‌زمان مشترک | پیاده‌سازی و CI موفق | single-flight بر اساس endpoint + insCode و حداکثر چهار درخواست مستقل هم‌زمان؛ تست هم‌زمانی موفق. |
| موتور کوتاه جریان سفارش | پیاده‌سازی و آزمون واحد موفق | منطق کوتاه در `FlowEngine` است؛ ورودی آن ClientType ندارد؛ آزمون عددی نمونه موفق است. |
| موتور کوتاه پول هوشمند | پیاده‌سازی و آزمون واحد موفق | `SmartMoneyEngine` فقط پس از دریافت ClientType تازه اجرا می‌شود؛ آزمون عددی نمونه موفق است. |
| تجمیع دقیقه‌ای خروجی کوتاه | پیاده‌سازی و آزمون واحد موفق | `ShortEngineHistoryStore` side-effect ثبت امتیاز و قیمت مرجع را برای مراحل بعدی نگه می‌دارد؛ UI بلوک یا آرشیو ساخته نشده است. |
| زمان‌بندی و چرخه سرویس | اصلاح و CI موفق | فاصله start-to-start، worker pool، استقلال موتورها، عدم هم‌پوشانی و ایزوله‌بودن خطای نمادها تست شده‌اند. |
| تنظیمات کوتاه | پیاده‌سازی و آزمون واحد موفق | پیش‌فرض‌ها، محدوده‌ها، رد مقدار نامعتبر و ذخیره/بازیابی DataStore آزمون شده‌اند. |
| Build و تست خودکار | موفق برای بازبینی Scheduler | GitHub Actions run `46716607724` روی کد commit `48cf8ec6c17acfe86d93603ad2b8e2550ab379d0` تست‌ها، assembleDebug و آپلود APK را با موفقیت اجرا کرده است. |
| مرحله 2 | پیاده‌سازی و CI موفق؛ اعتبارسنجی نهایی ناقص | آزمون دستگاه/سرویس واقعی، تطبیق golden کامل و آزمون یکپارچه اشتراک InstrumentInfo باقی مانده‌اند؛ بنابراین مرحله هنوز کامل اعلام نمی‌شود. |

## تغییرات کد مرحله 2

- `MarketDataRequestCoordinator.kt`: single-flight هم‌زمان، کلید endpoint + insCode، پاک‌سازی امن هنگام لغو و سقف سراسری ۴ درخواست هم‌زمان برای هماهنگی موتورها با دریافت رصد صف.
- `MarketDataReceiver.kt`: عبور درخواست‌های رصد صف از هماهنگ‌کننده؛ منطق تشخیص صف دست‌نخورده است.
- `TsetmcApi.getClientType` و `InstrumentRepository.fetchClientType`: دریافت ClientType از همان HTTP client و تنظیمات TLS موجود؛ فقط موتور پول هوشمند آن را مصرف می‌کند.
- `FlowEngine.kt` و `SmartMoneyEngine.kt`: محاسبات کوتاه مستقل؛ بدون hookهای موتور میانی.
- `ShortEngineHistoryStore.kt`: حفظ side-effect ثبت امتیاز/قیمت در bucket دقیقه‌ای برای مراحل بعد؛ بدون UI بلوک یا آرشیو.
- `ShortEngineRegistry.kt`: دسترسی به نتایج جاری دو موتور.
- `ShortEngineScheduler.kt`: دو چرخه مستقل با فاصله start-to-start، worker pool سه‌تایی برای هر موتور و دریافت موازی endpointهای هر نماد؛ عدم هم‌پوشانی چرخه‌های یک موتور.
- `DataSyncService.kt`: اتصال Scheduler به سرویس موجود؛ سرویس اندرویدی جدید ساخته نشده است.
- `AppSettings.kt` و `SettingsRepository.kt`: دو تنظیم مستقل با اعتبارسنجی و ماندگاری.
- `SettingsScreen.kt`: دو ورودی مستقل با پیام خطای بازه.
- `DECISIONS.md`: ثبت ADR-002 در کنار D-006.

## تست‌های افزوده‌شده

- `MarketDataRequestCoordinatorTest`: اشتراک درخواست هم‌زمان، دریافت تازه در چرخه بعد و سقف هم‌زمانی سراسری چهار درخواست.
- `FlowEngineTest`: نمونه عددی امتیاز و پنجره‌های کوتاه Flow.
- `SmartMoneyEngineTest`: نمونه عددی امتیاز کوتاه Smart Money.
- `ShortEngineHistoryStoreTest`: تجمیع دقیقه‌ای و مرز ساعت بازار.
- `ShortEngineSchedulerTest`: فاصله start-to-start برای چرخه کوتاه و طولانی، عدم هم‌پوشانی، استقلال دو موتور، worker pool، پردازش تمام ۲۵ نماد، ایزوله‌بودن خطای یک نماد و توقف/شروع با monitoringEnabled.
- `AppSettingsTest`: پیش‌فرض‌ها، مرزها و رد مقادیر خارج از محدوده.
- `SettingsRepositoryTest`: ذخیره/بازیابی DataStore و رد مقدار نامعتبر پیش از نوشتن.

## اجرای واقعی CI

- آخرین CI برای کد فعلی: [Build APK — run 46708629879](https://github.com/Miaadzp/convert-opt/actions/runs/46708629879) روی commit `6f9b596c064775267cb160080362d4fd26bd4a6a` — موفق.
- دستور تست: `./gradlew testDebugUnitTest --stacktrace` — در همین اجرای CI موفق.
- دستور Build: `./gradlew assembleDebug --stacktrace` — در همین اجرای CI موفق.
- آپلود artifact مربوط به APK در همین اجرای workflow نیز موفق بود.

## موارد باقی‌مانده پیش از اعلام تکمیل مرحله 2

1. اجرای آزمون یکپارچه روی دستگاه/شبیه‌ساز برای تأیید ادامه کار با بسته بودن تب و رفتار واقعی Foreground Service.
2. آزمون مشخصی که هم‌زمانی `GetInstrumentInfo` را بین مصرف‌کنندگان مختلف اثبات کند؛ در حال حاضر مسیر دریافت از هماهنگ‌کننده عبور می‌کند و رفتار عمومی single-flight آزمون شده است.
3. تکمیل golden tests برای چند توالی داده و مقایسه تمام خروجی‌های کوتاه با مرجع 2.8 و 2.9؛ فعلاً تطبیق توابع مرجع و fixtureهای عددی نمونه انجام شده است.
4. سنجش نرخ درخواست و زمان تکمیل چرخه با watchlist بزرگ در برابر محدودیت‌های واقعی TSETMC.

## محدودیت اجرایی اندروید

سرویس موجود از نوع Foreground Service با نوع `dataSync` است. اجرای دائمی پس از force-stop، reboot بدون راه‌اندازی مجدد، یا محدودیت سهمیه/زمان اجرای Android تضمین نمی‌شود؛ این محدودیت با D-006 سازگار است.

## وضعیت نهایی مرحله

کد مرحله 2 در شاخه ثبت شده و تست‌های واحد و Build خودکار موفق‌اند؛ اما به علت موارد یکپارچه‌سازی و golden test بالا، مرحله 2 هنوز «کامل» اعلام نمی‌شود.


## بازبینی اصلاحی Scheduler — 2026-12-01

### تغییرات
- فاصله refresh اکنون هدف فاصله بین شروع دو چرخه است؛ زمان پردازش از فاصله هدف کم می‌شود و در صورت طولانی‌شدن چرخه، تأخیر اضافه اعمال نمی‌شود.
- هر موتور worker pool ثابت سه‌تایی دارد؛ نمادها به‌صورت سری پردازش نمی‌شوند و تعداد نمادها truncate نمی‌شود.
- endpointهای مستقل هر نماد با coroutineهای موازی و supervisorScope شروع می‌شوند: دو درخواست برای Flow و سه درخواست برای Smart Money؛ خطای یک endpoint باعث لغو درخواست‌های مستقل دیگر یا مصرف‌کننده مشترک نمی‌شود.
- `MarketDataRequestCoordinator` سقف سراسری چهار درخواست هم‌زمان را اعمال می‌کند؛ این permit pool بین موتورهای کوتاه و مسیر `MarketDataReceiver` مشترک است.
- شکست یک نماد فقط همان نماد را از دست می‌دهد؛ شکست ClientType چرخه Smart Money همان نماد را رد می‌کند.

### تست‌های این بازبینی
- فاصله start-to-start وقتی پردازش کوتاه‌تر از interval است.
- شروع فوری چرخه بعدی وقتی پردازش از interval طولانی‌تر است.
- عدم هم‌پوشانی چرخه‌های یک موتور.
- استقلال Flow و Smart Money و ایزوله‌بودن خطای یک موتور.
- worker pool و پردازش ۲۵ نماد بدون سقف ۱۸/۱۴؛ خطای یک نماد مانع بقیه نمی‌شود.
- سقف چهار درخواست مستقل هم‌زمان در هماهنگ‌کننده مشترک.

### وضعیت اعتبارسنجی
- CI این بازبینی تکمیل و موفق شد: تست‌های واحد، assembleDebug و آپلود APK همگی موفق بودند.
- آزمون یکپارچه دستگاه/سرویس و golden tests کامل قبلی همچنان خارج از این بازبینی و باقی‌مانده‌اند.

- آخرین کد Scheduler تأییدشده: `48cf8ec6c17acfe86d93603ad2b8e2550ab379d0`.
- این به‌روزرسانی STATUS صرفاً مستندسازی نتیجه CI است و کد اجرایی را تغییر نمی‌دهد.


## بررسی ایراد دریافت داده واچ‌لیست — 2026-12-01

### شواهد گزارش Dropbox
- فایل بررسی‌شده: `/optionheatmap-diagnostic.txt`.
- جست‌وجوی `GetInstrumentSearch` و دریافت `GetInstrumentOptionMarketWatch/0` هر دو HTTP 200 و `JSON_PARSE_OK` داشته‌اند.
- کش قراردادهای اختیار با `OPTION_SEARCH_CACHE rows=1960` ثبت شده و وبملت resolve شده و snapshot اولیه واچ‌لیست را ساخته است.
- snapshot اولیه وبملت در 22:37:01 به وقت تهران با `priceNull=true`, `bestNull=true` و وضعیت‌های WAITING ثبت شده است.
- درخواست‌های `BestLimits` و `ClosingPriceInfo` در مسیر موتورهای کوتاه و سپس `ClientType` نیز HTTP 200 و `JSON_PARSE_OK` داشته‌اند.
- در گزارش، هیچ درخواست `GetInstrumentInfo` و هیچ `SNAPSHOT_PUBLISHED` پس از پاسخ‌های موتورهای کوتاه دیده نمی‌شود.

### علت قطعی
- درخواست‌های Scheduler موتورهای کوتاه مستقیماً به `FlowEngine` و `SmartMoneyEngine` می‌روند؛ خروجی آن‌ها در `MonitorDataStore.snapshots` نوشته نمی‌شود.
- مسیر تب رصد صف از `MonitorDataStore.refreshAll()` عبور می‌کند؛ پیش از این اصلاح، `DataSyncService` این تابع را فقط در `isMarketWindowOpen()` فراخوانی می‌کرد.
- timestamp گزارش 22:36 تا 22:37 به وقت تهران است؛ در این زمان شرط پنجره بازار false بوده و مسیر اختصاصی snapshot رصد صف اصلاً اجرا نشده است. بنابراین نبود درخواست `GetInstrumentInfo` و باقی‌ماندن snapshot اولیه WAITING با کد اجرا منطبق است.
- در مسیر رصد صف، شرط `attempt.complete` نیز قبلاً اعمال داده را به موفقیت هر سه endpoint وابسته می‌کرد؛ شکست یک endpoint باعث دورریختن داده معتبر دو endpoint دیگر می‌شد.

### اصلاحات
- `DataSyncService` اکنون `MonitorDataStore.refreshAll()` را در زمان فعال‌بودن رصد، خارج از ساعت معامله نیز فراخوانی می‌کند.
- `MonitorDataStore` هر داده‌ای را که endpoint آن با موفقیت parse شده مستقل در state اعمال می‌کند؛ خطا یا پاسخ خالی endpoint دیگر، داده معتبر را حذف نمی‌کند.
- در چرخه ناقص، تحلیل صف اجرا نمی‌شود و نتیجه صف قدیمی پاک می‌شود تا با قیمت/سفارش تازه مخلوط نشود.
- خارج از پنجره بازار، قیمت/سفارش/حدود قابل دریافت برای نمایش به‌روزرسانی می‌شوند؛ تحلیل QueueLogic و انتشار هشدار همچنان انجام نمی‌شود.
- منطق FlowEngine، SmartMoneyEngine، QueueLogic، Scheduler، تنظیمات و بازه‌های refresh تغییر نکرده‌اند.

### لاگ امن و تست‌ها
- `TsetmcApi` خلاصه parse هر endpoint را بدون payload یا مقادیر معاملاتی ثبت می‌کند: تعداد ردیف/قرارداد استخراج‌شده، فیلدهای ضروری و شمار کلیدهای شناخته‌شده.
- `InstrumentRepository` خطای مرحله مدل‌سازی/parse را با نام endpoint و نوع exception ثبت می‌کند؛ بدنه کامل پاسخ لاگ نمی‌شود.
- `MarketSnapshotPartialDataTest`: حفظ داده معتبر یک endpoint هنگام خطا/پاسخ خالی/خطای parse endpoint دیگر.
- `TsetmcApiParserTest`: fixtureهای ساختاریافته و پاک‌سازی‌شده برای `GetInstrumentInfo`, `ClosingPriceInfo`, `BestLimits` و تست پاسخ خالی و فیلد ضروری نامعتبر.
- گزارش Dropbox شامل payload خام نیست و در مخزن نیز fixture خام API موجود نبود؛ بنابراین fixtureهای parser، بازسازی حداقلی از ساختار فیلدهای مورد انتظارند و نباید به‌عنوان payload واقعی وبملت معرفی شوند.

### اعتبارسنجی
- CI برای commit کد `45e7111f048530cd8033b6366b7824ecaf45b02b` در حال اجرا هنگام ثبت این یادداشت بود: run [46724438364](https://github.com/Miaadzp/convert-opt/actions/runs/46724438364).
- نتیجه `testDebugUnitTest` و `assembleDebug` در این مرحله هنوز تأیید نشده است؛ تا دریافت نتیجه موفق، این اصلاح را از نظر build نهایی تأییدشده اعلام نکن.


## مرحله ۳ — موتورهای میان‌مدت (تکمیل فنی با شواهد CI، 2026-12-02)

### پیاده‌سازی
- مرجع معماری/رفتار اصلی: `Claud.md` و `index(5).html` نسخه 2.8؛ مرجع منطق میان‌مدت: فقط توابع `pushMidSample`، `sumMid`، `scoreFlowMid` و `scoreSmartMid` در `option-chain-smart-v2.9.html`.
- `MidSampleHistory` semantics دقیق جایگزینی نمونه را حفظ می‌کند: در فاصله کمتر از gap، عضو آخر با داده تازه جایگزین و timestamp آن به‌روز می‌شود، اما `lastMidSample` ثابت می‌ماند. نمونه جدید فقط با رسیدن فاصله از آخرین نمونه‌برداری واقعی به gap اضافه می‌شود.
- پنجره‌ها، ضرایب، فیلترهای تعداد نمونه، آستانه‌های bias و پاک‌سازی تاریخچه بیش از چهار ساعت منتقل شده‌اند.
- Flow Mid فقط از خروجی موفق `FlowEngine` و Smart Money Mid فقط از خروجی موفق `SmartMoneyEngine` تغذیه می‌شود؛ هیچ endpoint یا درخواست شبکه تازه‌ای اضافه نشده است.
- تنظیمات مستقل Flow Mid و Smart Money Mid در DataStore ذخیره می‌شوند؛ هر دو پیش‌فرض 60 ثانیه و محدوده مجاز 30 تا 300 ثانیه دارند. مقدار نامعتبر در UI و repository رد می‌شود.
- تغییر تنظیم میان‌مدت به‌تنهایی چرخه دریافت کوتاه متناظر را restart نمی‌کند؛ بازه کوتاه و بازه میان‌مدت دو کنترل جدا هستند.
- اجرای موتورهای میان‌مدت در چرخه پس‌زمینه موجود و پس از موفقیت موتور کوتاه است؛ به باز بودن تب یا نمای انتخاب‌شده وابسته نیست.
- خطای Flow Mid و Smart Money Mid مستقل ثبت و ایزوله می‌شود.

### فایل‌های تغییرکرده
- `core/src/main/java/ir/miaad/optionheatmap/core/monitor/MidEngines.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/monitor/ShortEngineRegistry.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/service/ShortEngineScheduler.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/settings/AppSettings.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/settings/SettingsRepository.kt`
- `app/src/main/java/ir/miaad/optionheatmap/SettingsScreen.kt`
- `core/src/test/java/ir/miaad/optionheatmap/core/monitor/MidEnginesTest.kt`
- `core/src/test/java/ir/miaad/optionheatmap/core/settings/MidRefreshSettingsTest.kt`
- `core/src/test/java/ir/miaad/optionheatmap/core/settings/MidRefreshSettingsRepositoryTest.kt`
- `core/src/test/java/ir/miaad/optionheatmap/core/service/ShortEngineSchedulerTest.kt`

### شواهد CI
- کد مرحله ۳: commit `9cae0381be2b34b343b0e7e28a17000a0fc5be84`.
- workflow: [run 46756083410](https://github.com/Miaadzp/convert-opt/actions/runs/46756083410)، attempt 2، نتیجه نهایی `success`.
- `./gradlew testDebugUnitTest --stacktrace`: موفق؛ `:core:testDebugUnitTest` اجرا شد و ماژول‌های feature/app فاقد source test با `NO-SOURCE` گزارش شدند.
- `./gradlew assembleDebug --stacktrace`: موفق؛ taskهای `:core:assembleDebug`، `:app:assembleDebug` و featureها موفق شدند.
- Upload artifact در همان workflow موفق بود.
- اجرای محلی Gradle در محیط این گفتگو انجام نشد؛ نتیجه موفق مربوط به CI است، نه تست محلی.
- آزمون runtime روی دستگاه واقعی انجام نشده است؛ بنابراین رفتار واقعی سرویس پس‌زمینه روی دستگاه هنوز تأیید میدانی نشده است.

### وضعیت
- مرحله ۳ از نظر پیاده‌سازی، تست واحد CI و build قابل تکمیل است.
- عدم اجرای تست محلی و عدم آزمون دستگاه به‌عنوان محدودیت‌های اعتبارسنجی ثبت می‌شوند؛ این موارد به معنی ادعای تست محلی یا تأیید runtime نیستند.


## مرحله ۴ — جدول جریان سفارش و سوئیچ نمای کوتاه/میانی (2026-12-02)

### پیاده‌سازی
- تب سوم با عنوان «جریان سفارش» به جدول Order Flow متصل شد.
- سوئیچ دوحالته «کوتاه» و «کوتاه و میانی» در AppShell نگهداری می‌شود؛ با جابه‌جایی تب از بین نمی‌رود و برای استفاده مشترک تب پول هوشمند در مرحله 6 آماده است.
- جدول، خروجی جاری ShortEngineRegistry.flow.results و ShortEngineRegistry.flowMid.results را مستقیم مشاهده می‌کند و با insCode به ترتیب واچ‌لیست متصل می‌کند.
- حالت کوتاه ستون‌های جدول مرجع را نمایش می‌دهد؛ حالت ترکیبی فقط دو ستون «امتیاز میانی» و «سیگنال میانی» را اضافه می‌کند.
- رنگ سیگنال میان‌مدت فقط در امتیازهای 3 یا بیشتر و منفی 3 یا کمتر فعال می‌شود.
- تغییرات صرفاً در لایه نمایش است؛ هیچ درخواست API، محاسبه موتور، زمان‌بندی، Queue Monitor، موتور Smart Money، آرشیو یا بلوک زمانی تغییر نکرد.
- ماژول feature-flow-smart فقط به core وابسته است و به ماژول feature-monitor-option وابستگی ندارد.

### فایل‌های تغییرکرده
- app/src/main/java/ir/miaad/optionheatmap/AppShell.kt
- feature-flow-smart/build.gradle.kts
- feature-flow-smart/src/main/java/ir/miaad/optionheatmap/flowsmart/FlowOrderScreen.kt
- feature-flow-smart/src/main/java/ir/miaad/optionheatmap/flowsmart/FlowTablePresentation.kt
- feature-flow-smart/src/test/java/ir/miaad/optionheatmap/flowsmart/FlowTablePresentationTest.kt

### تست‌های افزوده‌شده
- تغییر رفت‌وبرگشتی حالت نمایش و تشخیص نمایش/عدم نمایش ستون‌های میانی.
- حفظ ترتیب واچ‌لیست و حذف نماد غیرفعال از جدول.
- اتصال نتیجه کوتاه و میان‌مدت به نماد درست بر اساس insCode.
- آستانه رنگ میان‌مدت در +3 و -3، شامل مرزها و مقادیر نامعتبر.

### شواهد CI
- commit کد نهایی: 762ac46785f7b476aa21874ca94ac786590552e4.
- GitHub Actions: run 46812561494 — نتیجه نهایی success.
- ./gradlew testDebugUnitTest --stacktrace: موفق؛ :core:testDebugUnitTest و :feature-flow-smart:testDebugUnitTest اجرا شدند؛ دو ماژول دیگر NO-SOURCE بودند.
- ./gradlew assembleDebug --stacktrace: موفق؛ ماژول‌های core، app و هر دو feature با موفقیت assemble شدند.
- آپلود artifact با نام app-debug موفق؛ artifact ID: 15571228316.
- اجرای محلی Gradle در این محیط انجام نشد؛ شواهد اجرای تست و Build مربوط به CI است.
- آزمون دیداری روی دستگاه واقعی یا شبیه‌ساز انجام نشده است.

### وضعیت مرحله
- پیاده‌سازی، تست واحد و Build در CI موفق‌اند.
- مرحله ۴ هنوز کامل اعلام نمی‌شود؛ اعتبارسنجی دیداری جدول، اسکرول افقی/عمودی و تغییر سوئیچ روی دستگاه یا شبیه‌ساز باقی مانده است.


## مرحله ۵-A — طراحی نهایی زیرساخت آرشیو (2026-12-02)

### نتیجه بازبینی و تصمیم مالک
- Room 2.8.5 در ماژول `core` از نظر معماری تأیید شد؛ پیاده‌سازی هنوز انجام نشده است.
- KSP2 2.3.12 گزینه پیشنهادی باقی ماند، اما سازگاری کامل زنجیره Kotlin 2.3.21 + AGP 9.5.0 + Gradle 9.6.0 + KSP2 2.3.12 قطعی اعلام نشد.
- هیچ نسخه‌ای از ابزارهای فعلی پروژه در این مرحله تغییر نکرد.
- چهار فرض مالک از `Claud.md` تأیید و در `DECISIONS.md` از حالت باز خارج شدند: سقف 20 روز کاری دارای داده، حفظ snapshot نمادهای حذف‌شده از واچ‌لیست، reset حافظه محاسباتی چهار موتور در روز جدید تهران، و قاعده مستقل ستون صف پول هوشمند.
- «امروز» همیشه اولین گزینه و جدا از فهرست آرشیو روزهای گذشته است.

### طرح داده تثبیت‌شده
- Room در `core` با سه موجودیت منطقی `archive_days`، `archive_symbols` و `archive_engine_minutes`.
- هویت تاریخی نماد با `insCode` و snapshot نام/نام کامل/ترتیب روزانه حفظ می‌شود.
- هر دقیقه برای هر یک از چهار موتور نوع مستقل دارد: Flow Short، Flow Mid، Smart Money Short و Smart Money Mid.
- مدل داده شامل بیشینه امتیاز خرید/فروش، شمار سیگنال هر جهت، timestamp اولین سیگنال هر جهت، مجموع/تعداد قیمت معتبر و آخرین قیمت است؛ این داده‌ها برای بازسازی شدت، پله رنگ، تقسیم دوطرفه و جزئیات قیمت کافی‌اند.
- خروجی هر چهار موتور مستقل و بدون وابستگی به باز بودن تب ثبت می‌شود. خروجی‌های محاسبه‌شده میان‌مدت نیز ثبت می‌شوند، نه فقط نمونه‌هایی که در تاریخچه داخلی Mid نگه داشته می‌شوند.
- خطای یک موتور نباید مانع ثبت خروجی موفق موتور دیگر شود؛ مرز تراکنش و مدیریت خطا در سطح خروجی موتور ایزوله خواهد بود.
- حافظه محاسباتی روزانه از دیتابیس آرشیو جداست و آرشیو هرگز ورودی موتور نیست.

### زمان‌بندی، آرشیو و بازیابی
- منطقه زمانی مرجع `Asia/Tehran`; بلوک‌ها فقط در بازه [08:45, 12:30) و در دقیقه‌های 0 تا 224 ثبت می‌شوند.
- فهرست آرشیو شامل روزهای گذشته دارای داده، به ترتیب جدید به قدیم است؛ «امروز» یک گزینه ثابت و مجزا باقی می‌ماند.
- سقف نگهداری 20 روز کاری دارای داده است؛ روز بدون داده در شمارش نیست و امروز در صورت داشتن داده جزو سقف 20 روز محسوب می‌شود.
- `reconcileDay` در شروع برنامه، شروع سرویس و پیش از اولین ثبت روز اجرا می‌شود تا روزهای OPEN قدیمی، حتی پس از چند روز خاموشی، به ARCHIVED تبدیل شوند.
- خواندن تاریخچه فقط از DAO محلی انجام می‌شود و هیچ درخواست تازه‌ای به API بازار نمی‌فرستد.
- در نمای آرشیو جدول‌های عددی پنهان می‌شوند و سوئیچ دو/چهار ردیف همچنان اعمال می‌شود.

### فایل‌های مستندات تغییرکرده
- `DECISIONS.md`: ADR-003 از پیشنهاد باز به طراحی تأییدشده تغییر کرد؛ مدل داده، semantics ثبت چهار موتور، فرمول بازسازی بلوک، نگهداری و تفکیک سازگاری ابزارها ثبت شد. چهار فرض تأییدشده از فهرست موارد باز خارج شدند.
- `STATUS.md`: نتیجه تصمیم مالک، طرح نهایی و موارد باقی‌مانده ثبت شد.

### موارد باقی‌مانده پیش از پیاده‌سازی
1. اعتبارسنجی عملی KSP2 2.3.12 در زنجیره build موجود؛ سازگاری کامل از روی حداقل نسخه‌های مستند فرض نمی‌شود.
2. قرارداد immutable خروجی‌های چهار موتور و نحوه تحویل مستقل آن‌ها به Recorder در مرحله کدنویسی.
3. مقدار اولیه و سیاست تکامل `block_format_version`.
4. سیاست retry و ثبت خطای نوشتن یک خروجی موتور، با حفظ استقلال موتورهای دیگر.

### وضعیت اجرا
- این گام فقط مستندات طراحی را تغییر داد.
- هیچ کد اجرایی، UI، entity، DAO، تنظیم build یا نسخه ابزار پروژه تغییر نکرد.
- تست‌ها و Build اجرا نشدند؛ طبق تصمیم مالک، اجرای تست‌ها به پایان تمام مراحل موکول است.


## مرحله ۵-B1 — قرارداد Recorder و اتصال مفهومی چهار موتور (2026-12-02)

### پیشنهاد اصلاح‌شده — همچنان در انتظار تأیید نهایی مالک
- Resultهای واقعی چهار موتور بررسی شدند:
  - Flow Short و Smart Money Short: symbol, insCode, timestampMs, price, metrics.score, metrics.bias.
  - Flow Mid و Smart Money Mid: همین فیلدها با metrics.score و metrics.bias.
- قرارداد envelope فقط شامل metadataهای observationId و engineType و فیلدهای واقعی Result یعنی timestampMs, score, bias, price, symbol, insCode است. فیلدهای فرضی engineBias, signalDirection و validPrice حذف شدند؛ bias خام مبنای تشخیص جهت است و score دوباره محاسبه نمی‌شود.
- observationId بلافاصله هنگام ساخت envelope از UUID تصادفی ساخته می‌شود، در تمام retryهای همان write ثابت می‌ماند و با قید یکتایی receipt محافظت می‌شود. پس از restart، صف حافظه‌ای و شناسه‌های commit‌نشده بازیابی نمی‌شوند؛ محاسبه مجدد یک observation جدید با شناسه جدید است و gap تاریخی ممکن است.
- ترتیب Scheduler اصلاح شد: محاسبه Mid متناظر باید پیش از هر تعامل با Recorder تمام شود. سپس offer کوتاه و میانی جدا و غیرمسدودکننده انجام می‌شوند.
- استقلال واقعی فقط با چهار Channel مجزا تعریف نمی‌شود: producer از trySend استفاده می‌کند و هیچ send تعلیقی، انتظار ظرفیت یا await نوشتن در مسیر موتور ندارد. نتیجه ناموفق offer کوتاه حق جلوگیری از offer میانی را ندارد؛ همین قاعده برای جفت Smart Money برقرار است.
- سیاست اشباع صف: drop-latest صریح برای همان EngineType؛ بدون انتظار و بدون retry صف. رخداد RECORDER_QUEUE_FULL_DROPPED با engineType، insCode، observationId و عمق صف در DiagnosticLog ثبت می‌شود. ظرفیت اولیه پیشنهادی هر صف 256 است.
- خطای write پس از پذیرش صف: یک تلاش اولیه و حداکثر دو retry با backoff پیشنهادی 1 و 5 ثانیه؛ همان observationId ثابت می‌ماند. پس از exhaustion رخداد RECORDER_WRITE_FAILED ثبت می‌شود.
- هر worker تراکنش مستقل دارد. قفل writer مشترک SQLite می‌تواند commitها را serialize و تأخیر موقت ایجاد کند؛ تضمین، استقلال producer/channel و عدم سرایت خطا یا rollback است، نه commit موازی یا latency صفر.
- هیچ تغییری در الگوریتم، API، UI، Build، dependency یا نسخه ابزار انجام نشد.

### فایل‌های مستندات تغییرکرده
- فقط DECISIONS.md و STATUS.md.

### موارد باقی‌مانده
1. تأیید نهایی مالک برای قرارداد و سیاست drop-latest در اشباع صف؛ این سیاست از دست‌رفتن صریح داده همان موتور را می‌پذیرد تا موتورهای دیگر و محاسبه Mid متوقف نشوند.
2. تأیید مالک برای محدودیت عدم دوام صف در restart یا تصمیم جداگانه درباره durable outbox.
3. در مرحله پیاده‌سازی، adapter باید دقیقاً فیلدهای Resultهای واقعی را map کند و از محاسبه مجدد score/bias خودداری کند.
4. پیاده‌سازی باید trySend مستقل و ترتیب «محاسبه Short، محاسبه Mid، سپس offer هر دو» را رعایت کند.
5. تست و Build فقط در پایان تمام مراحل اجرا می‌شوند؛ در این مرحله اجرا نشدند.

### اعتبارسنجی
- این تغییر فقط مستندات طراحی را اصلاح کرد.
- تست و Build اجرا نشدند.