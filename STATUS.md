# STATUS.md — وضعیت واقعی پروژه

- مخزن: `Miaadzp/convert-opt`
- شاخه: `lewis`
- مرجع نیازمندی: `Claud.md`
- آخرین به‌روزرسانی: 2026-12-24 — افزودن شاخه `feature/lightweight-diagnostics` (تشخیص سبک، نگهداری ۱ ساعته، اصلاح بازیابی رویدادهای قدیمی آرشیو)؛ بازبینی قبلی: 2026-12-17 (commit `6a6d18e`)

## به‌روزرسانی تشخیص سبک — 2026-12-24 (شاخه `feature/lightweight-diagnostics`)
- وضعیت زنده در `DiagnosticStatusCenter` متمرکز شد و نوار وضعیت و صفحه پزشک از همین منبع می‌خوانند.
- `DiagnosticEventStore` رویدادمحور شد: هر دوره فعال/رفع `issueId` و شناسه یکتا دارد، تکرار همان مشکل رویداد جدید نمی‌سازد، و تاریخچه رفع‌شده پنجره ۱ ساعته و سقف سخت ۲۰۰ رویداد دارد.
- نگهداری لاگ متنی خام از ۳۶ ساعت به ۱ ساعت کاهش یافت و ثبت هر خطای تکراری به‌عنوان رویداد ساختاریافته حذف شد.
- هنگام بازیابی فقط مشکلات فعال چهار صف Outbox بازیابی می‌شوند؛ رویدادهای قدیمی `archive.*` بدون تولیدکننده در اولین همگام‌سازی رفع می‌شوند.
- در حالت خاموش‌بودن رصد، مشکلات خارجی نیز از وضعیت زنده پنهان می‌مانند و فقط `monitoring.off` نمایش داده می‌شود.
- CI شاخه برای commit `4f6f68b` موفق بود (run `51295034130`)؛ پس از اصلاحات این شاخه، `testDebugUnitTest` و `assembleDebug` به‌صورت محلی نیز موفق اجرا شدند.

## خلاصه وضعیت (ثبت‌شده در 2026-12-03؛ برای وضعیت جاری بخش «نمای وضعیت جاری» و بخش پایانی سند را ببینید)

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
- `core/src/test/java/ir/miaad/optionheatmap/core/service/ShortEngineSchedulerTest.kt` (تنظیم صریح وضعیت واقعی سرویس در تست‌های Scheduler)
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


## مرحله ۵-A1 — طراحی نهایی زیرساخت آرشیو (2026-12-02)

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


## مرحله ۵-B1 — بازبینی اصلاحی قرارداد Recorder و سیاست تحویل (2026-12-02)

### وضعیت
- مرحله ۵-B1 هنوز تأیید نهایی مالک را ندارد و هیچ پیاده‌سازی اجرایی مجاز نیست.
- سیاست drop-latest از حالت پیشنهاد عادی خارج شد؛ سه گزینه Backpressure مستقل، Durable overflow و Drop-latest اضطراری مقایسه شدند.
- پیشنهاد فعلی: Durable overflow مستقل برای هر EngineType؛ صف RAM فقط بافر محدود است. Drop-latest فقط آخرین راهکار اضطراری پس از پرشدن/خرابی ظرفیت پایدار و با تأیید مالک است.
- محدودیت بنیادی منابع ثبت شد: با حافظه و دیسک محدود، تضمین هم‌زمان عدم حذف، عدم backpressure و تولید نامحدود ممکن نیست. در quota کامل یک مسیر، backpressure همان مسیر اجتناب‌ناپذیر است.
- چون Mid از Result کوتاه متناظر تغذیه می‌شود، توقف تولید Short در اثر پرشدن کامل ظرفیت پایدار می‌تواند ورودی Mid در چرخه‌های بعدی را نیز متوقف کند. ادعای استقلال مطلق در این مرز صحیح نیست.

### قرارداد داده و هویت observation
- Resultهای واقعی چهار موتور: symbol، insCode، timestampMs، price، metrics.score و metrics.bias.
- envelope immutable فقط شامل observationId، engineType، timestampMs، score، bias، price، symbol و insCode است؛ فیلدهای فرضی engineBias، signalDirection و validPrice وجود ندارند.
- score و bias عیناً از Result کپی می‌شوند؛ Recorder نباید score یا threshold را دوباره محاسبه کند.
- observationId هنگام ساخت envelope و با UUID تصادفی ساخته می‌شود؛ در retry و replay ثابت می‌ماند. receipt یکتا از aggregate تکراری جلوگیری می‌کند.
- صف RAM به‌تنهایی durable نیست. فقط داده‌ای که در outbox پایدار commit شده باشد، پس از restart قابل بازیابی و replay است.

### ترتیب محاسبه و استقلال تحویل
- ترتیب هر چرخه نماد: محاسبه Short، محاسبه Mid متناظر، ساخت هر دو envelope، سپس آغاز مستقل تحویل هر دو.
- هیچ wait، send تعلیقی، write یا تعامل Recorder بین محاسبه Short و Mid مجاز نیست.
- تحویل Short نباید به‌صورت ترتیبی پیش از آغاز تحویل Mid منتظر ظرفیت یا پایان write بماند. چهار مسیر تحویل EngineType مستقل‌اند.
- استقلال صف‌های حافظه‌ای به‌تنهایی کافی نیست؛ اگر Scheduler روی صف Short منتظر بماند، چرخه‌های بعدی Short اجرا نمی‌شوند و Mid نیز ورودی جدیدی دریافت نمی‌کند. مسیر محاسبات باید از انتظار Recorder جدا بماند.
- SQLite در یک فایل مشترک همچنان یک writer lock دارد و می‌تواند commitها را serialize کند؛ جداسازی workerها تضمین latency صفر نمی‌دهد.

### مقایسه گزینه‌ها
1. **Backpressure مستقل در RAM:** تا وقتی process زنده است داده صف‌شده را حذف نمی‌کند و مصرف RAM محدود است؛ اما صف bounded با اشباع، همان EngineType را متوقف/منتظر می‌کند. اگر این انتظار در Scheduler مشترک باشد، Mid چرخه‌های بعدی نیز به‌طور غیرمستقیم متأثر می‌شود. در restart داده‌های RAM از بین می‌روند. به‌تنهایی برای آرشیو قابل اتکا کافی نیست.
2. **Durable overflow:** پس از commit در spool، داده در restart باقی می‌ماند و قابل replay است. مصرف RAM محدود و مصرف دیسک تابع backlog است؛ پیچیدگی متوسط تا زیاد شامل quota، replay، cleanup، idempotency و recovery. با writerهای مستقل، عقب‌ماندگی عادی یک مسیر به مسیرهای دیگر سرایت منطقی نمی‌کند؛ اگر از یک فایل SQLite استفاده شود، قفل writer می‌تواند تأخیر موقت مشترک ایجاد کند.
3. **Drop-latest اضطراری:** ساده و بدون انتظار است، اما داده همان EngineType را حذف می‌کند و آرشیو را ناقص می‌سازد. فقط پس از شکست ظرفیت پایدار قابل بررسی است و باید loss ledger پایدار شامل EngineType، insCode، شمار حذف، اولین/آخرین timestamp و علت داشته باشد. DiagnosticLog عادی به‌تنهایی تضمین ثبت فقدان نیست.

### طراحی پیشنهادی برای گام بعد
- durable outbox/spool مستقل برای هر EngineType منبع حقیقت باشد؛ RAM queue صرفاً بافر محدود و سریع.
- workerهای چهار مسیر مستقل باشند؛ replay پس از restart با همان observationId و receipt یکتا انجام شود.
- درج receipt و aggregate اتمیک است؛ خطای aggregate، رکورد durable را pending نگه می‌دارد. پس از پذیرش پایدار، یک تلاش اولیه و حداکثر دو retry با backoff پیشنهادی 1s و 5s انجام می‌شود؛ پس از exhaustion، RECORDER_WRITE_FAILED ثبت و رکورد برای recovery حفظ می‌شود. CancellationException retry نمی‌شود.
- ظرفیت با نرخ واقعی ورودی هر EngineType، اندازه متوسط envelope و مدت اختلال قابل تحمل محاسبه شود؛ ظرفیت ثابت 256 بدون اندازه‌گیری پذیرفته نیست.
- برای هر مسیر quota، هشدار high-water، backlog count، قدیمی‌ترین timestamp معوق و زمان آخرین commit پایدار ثبت شود.
- در quota کامل یا خرابی storage یک مسیر، backpressure فقط برای همان مسیر فعال شود. drop-latest فقط سیاست اضطراری و نیازمند تأیید صریح مالک است.
- انتخاب نوع spool با تصویب معماری A در ADR-004 حل شد: یک فایل Room مشترک با چهار صف مستقل. سقف و آستانه هشدار Outbox در ADR-005 و مرحله ۵-B2 تعیین شده‌اند؛ retry، backpressure، replay/recovery و رفتار disk-full همچنان باز هستند.

### وضعیت فایل‌ها و اعتبارسنجی
- این بازبینی فقط طراحی و مستندات را تغییر می‌دهد؛ هیچ کد اجرایی، API، UI، تنظیم Build، dependency یا نسخه ابزار تغییر نمی‌کند.
- تست و Build اجرا نمی‌شوند؛ طبق تصمیم مالک به پایان تمام مراحل موکول‌اند.
- دقت تاریخچه: متن مرحله ۵-B1 در STATUS.md در HEAD شاخه lewis وجود دارد، اما نباید بدون بررسی فهرست فایل‌های همان commit، تغییر آن را به commit d2b3833 نسبت داد. محتوای فایل در HEAD و تاریخچه commit دو گزاره متفاوت‌اند.


## مرحله ۵-A2 — پیاده‌سازی لایه دیتابیس و Outbox (2026-12-02)

### تصمیم معماری مالک
- معماری A تصویب شد: یک دیتابیس Room مشترک برای آرشیو و چهار صف پایدار Outbox مستقل بر اساس EngineType.
- چهار صف در یک جدول فیزیکی `archive_outbox` و با partition/query مستقل برای FLOW_SHORT، FLOW_MID، SMART_MONEY_SHORT و SMART_MONEY_MID پیاده‌سازی شده‌اند. قفل writer در فایل SQLite مشترک است.

### پیاده‌سازی انجام‌شده
- Entityهای `archive_days`، `archive_symbols`، `archive_engine_minutes`، `archive_observation_receipts` و `archive_outbox` ایجاد شدند.
- `ArchiveDatabase` با نسخه schema اولیه 1 و نام فایل مشترک `option-archive.db` ایجاد شد.
- `ArchiveDao` عملیات خواندن/نوشتن جداول و جداسازی queryهای چهار صف را فراهم می‌کند.
- `EngineObservation` با شناسه UUID ساخته می‌شود؛ شناسه جزئی از envelope است و در لایه ذخیره‌سازی دوباره تولید نمی‌شود.
- `ArchiveStorage` enqueue پایدار، خواندن صف‌ها، ثبت idempotent receipt، به‌روزرسانی aggregate دقیقه‌ای و تأیید Outbox را پیاده‌سازی می‌کند.
- درج Receipt، تغییر Aggregate و حذف رکورد Outbox در یک تراکنش Room هستند؛ شکست تراکنش باعث باقی‌ماندن Outbox pending می‌شود.
- سیاست نگهداری در لایه ذخیره‌سازی اعمال می‌شود: فقط روزهای دارای ردیف واقعی minute aggregate شمرده می‌شوند و Today در صورت داشتن داده جزو سقف 20 روز است. روز خالی/تعطیل بدون داده یا صرفاً دارای Outbox pending شمارش نمی‌شود.
- هر چهار صف از طریق `ArchiveOutboxQueues` به‌صورت handle مستقل در دسترس‌اند.

### فایل‌های تغییرکرده
- `DECISIONS.md`
- `STATUS.md`
- `core/src/main/java/ir/miaad/optionheatmap/core/archive/ArchiveObservation.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/archive/ArchiveEntities.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/archive/ArchiveDao.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/archive/ArchiveDatabase.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/archive/ArchiveStorage.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/archive/ArchiveOutboxQueues.kt`

### محدودیت‌ها و اعتبارسنجی
- Recorder و Scheduler به این لایه متصل نشده‌اند؛ هیچ موتور محاسباتی، UI یا تنظیم ساخت خارج از محدوده تغییر نکرده است.
- Worker، retry policy، backpressure و drop-latest پیاده‌سازی نشده‌اند؛ سقف ظرفیت و پاک‌سازی quota در مرحله ۵-B2 پیاده‌سازی شده‌اند.
- Build و Test اجرا نشده‌اند؛ schema JSON تولیدشده توسط Room compiler نیز تا اجرای Build در پایان مراحل هنوز تولید/تأیید نشده است.
- بنابراین کد و ساختار در مخزن ثبت شده‌اند، اما کامپایل و رفتار runtime هنوز تأیید نشده‌اند.


## مرحله ۵-B2 — سقف ظرفیت و مدیریت حذف Outbox (2026-12-02)

### مقایسه با نسخه پیش از تصمیم ظرفیت 1GB
- نقطه دقیق پیش از ورود تصمیم ظرفیت: commit `3de02c44add1754719e10e24c431effb13cecd76`. مقایسه Git تأیید می‌کند commit ظرفیت `c6d8fc9b23b874bc96513afc83ebd5b699c0446f` دقیقاً یک commit جلوتر از این نقطه است؛ بنابراین این baseline، والد مستقیم تغییر ظرفیت است.
- شاخه `backup-skeleton-20261201` با SHA `93ce8e5dc048ddc75ddd491c52c3b73d529c2001` بک‌آپ کامل قابل جایگزینی نیست؛ فایل‌های ArchiveStorage و ArchiveDatabase و ArchiveOutboxCapacity در آن موجود نیستند. از آن فقط به‌عنوان شاخه پشتیبان قدیمی‌تر یاد می‌شود، نه مبنای بازگردانی.
- تغییرات ضروری برای سیاست فعال حفظ شده‌اند: محاسبه اندازه منطقی payload، ستون اندازه payload و migration، quota مشترک، حذف FIFO فقط از Outbox، Batch حداکثر 100 رکورد، Audit پایدار و اتمیک، و API وضعیت ظرفیت/تاریخچه حذف.
- اصلاحات بعدی نسبت به پیاده‌سازی اولیه نیز حفظ شده‌اند: حذف فقط به اندازه فضای لازم از قدیمی‌ترین prefix، بررسی تعداد واقعی ردیف‌های حذف‌شده در برابر Audit، و defaultValue سازگار برای ستون payload size.
- بررسی کد فعلی نشان داد تغییرات 1GB/700MB/300MB فقط مقادیر سیاست و متن مستندات بودند؛ در HEAD فعلی مقادیر اجرایی 50MB/35MB هستند. هیچ منطق ظرفیت یا Audit نیازمند حذف یا بازنویسی نیست.

### تصمیم مالک و رفتار پیاده‌سازی
- تصمیم قطعی مالک در کد اعمال شد: سقف کل چهار صف Outbox برابر 50,000,000 بایت (50MB ده‌دهی) و مشترک بین هر چهار صف است؛ مقدار قبلی 1GB لغو شده است.
- حجم بر اساس payload منطقی هر observation pending محاسبه می‌شود: طول بایت UTF-8 فیلدهای متنی به‌علاوه اندازه ثابت فیلدهای عددی؛ اندازه فیزیکی فایل SQLite معیار نیست.
- آستانه هشدار اجرایی 35,000,000 بایت (70% از 50MB) است و در آن 15,000,000 بایت ظرفیت باقی می‌ماند. API فعلی capacityStatus() وضعیت مصرف، باقی‌مانده و هشدار را ارائه می‌کند.
- هنگام نیاز به فضا، قدیمی‌ترین pendingها بر اساس queue_id صعودی و در batchهای حداکثر 100 رکورد حذف می‌شوند. هر batch تراکنش مستقل دارد؛ برای آزادسازی فضای بیشتر، batchهای بعدی نیز جداگانه اجرا می‌شوند.
- برای هر EngineType حاضر در batch، ledger پایدار ثبت می‌شود: تعداد، نمادها، insCodeها، بازه timestamp و حجم منطقی حذف‌شده. ثبت ledger و حذف batch در یک تراکنش‌اند.
- حذف فقط از archive_outbox انجام می‌شود؛ جداول آرشیو تاریخی و Receiptها هدف این سیاست نیستند.
- چهار صف و queryهای pending/count آن‌ها مستقل باقی می‌مانند؛ سقف 50MB به کل backlog تعلق دارد.

### فایل‌های تغییرکرده
- core/src/main/java/ir/miaad/optionheatmap/core/archive/ArchiveEntities.kt
- core/src/main/java/ir/miaad/optionheatmap/core/archive/ArchiveDao.kt
- core/src/main/java/ir/miaad/optionheatmap/core/archive/ArchiveStorage.kt
- core/src/main/java/ir/miaad/optionheatmap/core/archive/ArchiveOutboxQueues.kt
- core/src/main/java/ir/miaad/optionheatmap/core/archive/ArchiveDatabase.kt
- core/src/main/java/ir/miaad/optionheatmap/core/archive/ArchiveOutboxCapacity.kt (جدید)
- DECISIONS.md
- STATUS.md

### موارد خارج از دامنه / باقی‌مانده
- Recorder و Scheduler به این API متصل نشده‌اند؛ هشدار در این مرحله به‌صورت وضعیت قابل‌خواندن از capacityStatus() ارائه شده و اعلان UI/سیستم‌عامل هنوز متصل نیست.
- retry نوشتن دیتابیس پیاده‌سازی یا تغییر نکرده است؛ reconnect سرویس بازار نیز دست‌نخورده است.
- در صورت نیاز به آزادسازی بیش از یک batch، enqueue تا پایان batchهای لازم ادامه می‌دهد؛ هر تراکنش محدود است، اما خود فراخوانی enqueue ممکن است منتظر چند batch بماند.
- سیاست retention برای ledger حذف‌ها هنوز تعریف نشده است.
- Build و Test اجرا نشده‌اند؛ migration و کد باید در اعتبارسنجی نهایی کامپایل و روی دیتابیس نسخه 1 بررسی شوند.


## جریان کاری فنی مستقل — Connection Recovery (2026-12-02)

### بررسی پیش از پیاده‌سازی
- `DataSyncService` سرویس Foreground با `START_STICKY`، Notification ID برابر 1001 و Channel موجود `data_sync_channel` است.
- `ShortEngineScheduler` دو حلقه مستقل Flow و Smart Money و workerهای محدود دارد؛ خطای هر نماد در سطح scheduler ثبت و جذب می‌شود.
- `MonitorDataStore` خطای هر endpoint را در `ApiAttemptStatus` نگه می‌دارد و قبلاً خطاها را فقط در سطح نماد log می‌کرد؛ سیگنال مرکزی نداشت.
- `MarketDataRequestCoordinator` فقط in-flight deduplication و سقف چهار درخواست هم‌زمان را اعمال می‌کند؛ سیاست اتصال یا Retry ندارد.
- `SettingsRepository` از Preferences DataStore موجود استفاده می‌کند؛ dependency جدیدی اضافه نشد.
- مجوز `ACCESS_NETWORK_STATE` در Manifest برنامه افزوده شد.

### پیاده‌سازی
- فایل جدید `core/src/main/java/ir/miaad/optionheatmap/core/network/ConnectionRecoveryController.kt`: کنترل مرکزی وضعیت شبکه، callback سیستم، probe، gate درخواست‌ها و یک زمان‌بند Retry نامحدود.
- قطعی اینترنت دستگاه با INTERNET + VALIDATED تشخیص داده می‌شود؛ خطای endpoint نماد مستقیماً قطعی سراسری فرض نمی‌شود و با وضعیت VERIFYING و Probe واقعی جست‌وجوی «فولاد» تأیید می‌شود.
- اگر ثبت `NetworkCallback` به هر دلیل شکست بخورد، فقط برای تشخیص وضعیت اینترنت از polling پشتیبان ۱۰ثانیه‌ای استفاده می‌شود؛ سیاست Retry سرور همچنان فقط در Controller مرکزی است.
- همه درخواست‌های عادی `TsetmcApi.getJson` از gate مرکزی عبور می‌کنند. Probe از gate بازیابی عبور نمی‌کند، اما مانند تمام درخواست‌ها از همان `MarketDataRequestCoordinator` و سقف چهار درخواست هم‌زمان استفاده می‌کند.
- `ShortEngineScheduler` پیش از اجرای هر چرخه نماد از gate مرکزی تبعیت می‌کند؛ Mid همچنان فقط از خروجی Short تغذیه می‌شود و درخواست شبکه جدا ندارد.
- `MonitorDataStore` نتیجه سه endpoint را با HTTP code واقعی به کنترل‌کننده گزارش می‌کند؛ یک endpoint خراب در کنار endpoint موفق، قطعی کلی اعلام نمی‌کند.
- retry delayها: 5s، 10s، 20s، 30s، 1m، 2m، 5m، 10m و پس از آن هر 10m؛ شمارنده بعد از پاسخ معتبر یا Probe موفق reset می‌شود.
- attempt، nextAttemptAt و پرچم عدم دسترسی TSETMC در Preferences DataStore ذخیره و در START_STICKY بازیابی می‌شوند.
- اعلان‌ها از همان Channel و ID موجود استفاده می‌کنند. onTimeout علت `ANDROID_DATA_SYNC_TIMEOUT` را ذخیره می‌کند، وضعیت واقعی سرویس را خاموش می‌کند، وضعیت درخواست کاربر و Retry را حفظ می‌کند و اعلان فعال را حذف می‌کند. بازگشت Activity به Foreground وضعیت runtime را بررسی و در صورت درخواست کاربر، سرویس را دوباره راه‌اندازی می‌کند.
- تنظیم کاربر در `monitoringRequested` و وضعیت واقعی سرویس در `monitoringEnabled` جدا ذخیره می‌شوند. collector سرویس و حلقه‌های Scheduler هر دو بر اساس `monitoringRequested` کار می‌کنند؛ `monitoringEnabled` فقط وضعیت واقعی سرویس را گزارش می‌کند. خاموش‌کردن رصد مسیر واحد توقف، پاک‌سازی Job/Probe/Retry و پاک‌کردن وضعیت پایدار Retry را اجرا می‌کند.
- درخواست‌های منتظر gate با توقف Controller لغو می‌شوند. لغو Coroutine درخواست HTTP فعال، اتصال اختصاصی همان درخواست را با `disconnect()` می‌بندد؛ Cancellation به‌عنوان خطای شبکه ثبت نمی‌شود.
- NetworkCallback برای هر رویداد وضعیت `activeNetwork` فعلی را دوباره می‌خواند و با نسخه رویداد، نتیجه callback قدیمی را نادیده می‌گیرد.
- تمام درخواست‌های TSETMC در خود `TsetmcApi` از Coordinator مشترک عبور می‌کنند؛ wrapper قبلی در `MarketDataReceiver` حذف شد تا permit تو در تو ایجاد نشود.

### فایل‌های تغییرکرده
- `core/src/main/java/ir/miaad/optionheatmap/core/network/ConnectionRecoveryController.kt` (جدید)
- `core/src/main/java/ir/miaad/optionheatmap/core/network/TsetmcApi.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/settings/SettingsRepository.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/settings/AppSettings.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/service/DataSyncService.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/data/MarketDataReceiver.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/service/ShortEngineScheduler.kt`
- `app/src/main/java/ir/miaad/optionheatmap/MainActivity.kt`
- `app/src/main/java/ir/miaad/optionheatmap/AppShell.kt`
- `app/src/main/java/ir/miaad/optionheatmap/SettingsScreen.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/service/ShortEngineScheduler.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/monitor/MonitorDataStore.kt`
- `app/src/main/AndroidManifest.xml`
- `DECISIONS.md`
- `STATUS.md`
- `core/src/test/java/ir/miaad/optionheatmap/core/network/ConnectionRetryPolicyTest.kt` (جدید)

### محدودیت‌ها و سناریوهای پوشش‌نداده
- Build و Test اجرا نشده‌اند؛ صحت کامپایل و رفتار runtime تأییدشده نیست.
- دسترس‌پذیری Probe به endpoint جست‌وجوی TSETMC و ساختار فعلی پاسخ آن وابسته است؛ تغییر قرارداد API ممکن است Probe را ناموفق کند.
- رفتار OEMهایی که callback شبکه را با تأخیر/نادرستی ارسال کنند روی دستگاه واقعی اعتبارسنجی نشده است.
- force-stop کاربر، توقف اجباری سیستم‌عامل، خاموشی دستگاه و محدودیت شش‌ساعته Android 15+ با Retry درون سرویس قابل دورزدن نیستند.
- خطاهای DataStore هنگام ذخیره Retry فقط log می‌شوند؛ در صورت خرابی پایدار ذخیره‌سازی، حفظ شمارنده پس از process restart تضمین نمی‌شود.
- پس از onTimeout سرویس متوقف می‌شود؛ راه‌اندازی مجدد فقط هنگام بازگشت Activity به Foreground و در صورت باقی‌ماندن درخواست کاربر انجام می‌شود. بازیابی خودکار در پس‌زمینه یا دورزدن سهمیه Android هدف نیست.

### خارج از محدوده
- الگوریتم موتورها، زمان‌بندی refresh، تعریف سقف چهار درخواست، endpointهای بازار، آرشیو و Recorder تغییر نکرده‌اند. فقط تمام فراخوانی‌های HTTP موجود به Coordinator مشترک متصل شدند.
- هیچ dependency یا نسخه ابزار پروژه تغییر نکرد.
- Build و Test طبق دستور مالک اجرا نشدند.


## جریان کاری فنی مستقل — چرخه عمر سرویس و مدیریت درخواست‌های شبکه (2026-12-02)

- تنظیم کاربر از وضعیت واقعی سرویس جدا شد: `monitoringRequested` قصد کاربر را نگه می‌دارد و `monitoringEnabled` وضعیت فعال ثبت‌شده سرویس را نشان می‌دهد. مقدار قدیمی `monitoring_enabled` برای مهاجرت تنظیم کاربر نیز استفاده می‌شود.
- `MainActivity.onResume` هنگام بازگشت به Foreground، وضعیت runtime سرویس را با درخواست پایدار کاربر تطبیق می‌دهد؛ شروع سرویس با guard سراسری در همان process از درخواست‌های هم‌زمان جلوگیری می‌کند.
- UI و اعلان توقف از مسیر واحد `DataSyncService.requestStop` / `ACTION_STOP` عبور می‌کنند؛ مسیر توقف، watcher و polling را متوقف، Scheduler را لغو، Controller و Probe/Retry را متوقف و وضعیت پایدار Retry را پاک می‌کند. اگر سرویس از قبل توسط Android متوقف شده باشد، همان helper وضعیت پایدار را پاک می‌کند.
- مسیر توقف تکراری Retry را فقط وقتی پاک می‌کند که `monitoringRequested` همچنان خاموش باشد؛ توقف دیررس نمی‌تواند درخواست جدید روشن‌شدن رصد را بازنویسی کند.
- Android 15 `onTimeout` در Scope مستقل از سرویس، خطاهای DataStore (از جمله IOException) را جداگانه می‌گیرد و در `finally` توقف Foreground، حذف Notification، آزادسازی WakeLock و `stopSelf()` را اجرا می‌کند؛ `stopSelf(startId)` استفاده نمی‌شود. Timeout حتی اگر Cleanup کاربر شروع شده باشد، مسیر نهایی مستقل خود را اجرا می‌کند.
- وضعیت `serviceInstanceActive`، `serviceStopping`، `restartRequestedAfterStop` و guard شروع، با یک `lifecycleLock` مشترک مدیریت می‌شوند. Cleanup در Scope اختصاصی و مستقل از Polling اجرا می‌شود؛ Start هم‌زمان هنگام توقف صف می‌شود و پس از `onDestroy` فقط یک‌بار راه‌اندازی خواهد شد.
- Stop اعلان دارای `monitoring_command_revision` است. ذخیره تغییر قصد کاربر Revision را اتمیک افزایش می‌دهد؛ PendingIntent فقط با Revision جاری پذیرفته می‌شود و تکمیل Stop نیز در یک DataStore edit شرطی است. Stop قدیمی نمی‌تواند قصد Start جدید را بازنویسی کند.
- `MarketDataRequestCoordinator` حذف کلید و تکمیل Deferred را در یک بخش بحرانی و در `NonCancellable` انجام می‌دهد؛ فقط منتظران همان درخواست درحال‌اجرا نتیجه مشترک می‌گیرند و درخواست چرخه بعدی Deferred تکمیل‌شده قبلی را دریافت نمی‌کند.
- `TsetmcApi` اتصال `HttpsURLConnection` مختص هر درخواست را در Cancellation handler نگه می‌دارد و در لغو Coroutine همان اتصال را disconnect می‌کند. Cancellation به‌عنوان خطای عادی شبکه به Recovery گزارش نمی‌شود.
- تمام درخواست‌های HTTP، از جمله Probe، داخل `MarketDataRequestCoordinator` اجرا می‌شوند؛ Probe فقط Recovery Gate را bypass می‌کند و سقف هم‌زمانی چهار درخواست را bypass نمی‌کند. wrapperهای بیرونی `MarketDataReceiver` و `ShortEngineScheduler` حذف شدند تا permit تو در تو ایجاد نشود؛ تمام درخواست‌ها از مرز مشترک HTTP محدود می‌شوند.
- رویدادهای `NetworkCallback` صرفاً trigger برای خواندن مجدد `activeNetwork` هستند؛ شماره نسخه رویداد از اعمال نتیجه محاسبه‌شده توسط callback قدیمی جلوگیری می‌کند.
- هیچ تغییر در الگوریتم موتور، فاصله Refresh، schema آرشیو، Outbox یا dependency انجام نشد. Build و Test طبق دستور اجرا نشدند.


---

# نمای وضعیت جاری و مرجع هم‌ترازی — 2026-12-03 (به‌روزرسانی جدول: 2026-12-17؛ جزئیات در بخش پایانی)

این بخش خلاصه وضعیت جاری است؛ جزئیات تاریخی، commitها، CIها و شواهد قبلی در بخش‌های بالاتر حفظ شده‌اند.

## مراحل محصول (دقیقاً مطابق Claud.md)

| مرحله محصول | عنوان | وضعیت واقعی |
|---|---|---|
| 1 از 6 | دریافت مشترک داده و رصد صف | تکمیل‌شده طبق اسناد و وضعیت قبلی؛ آزمون رگرسیون/اعتبارسنجی نهایی دستگاه همچنان باید مطابق شواهد تاریخی دیده شود. |
| 2 از 6 | موتورهای کوتاه و تنظیمات رفرش کوتاه | پیاده‌سازی شده و CI موفق؛ مرحله هنوز کامل اعلام نمی‌شود. آزمون یکپارچه دستگاه/سرویس، golden tests کامل و سنجش نرخ درخواست/واچ‌لیست بزرگ باقی است. |
| 3 از 6 | موتورهای میانی و تنظیمات رفرش میانی | پیاده‌سازی شده (`MidEngines.kt`) و تست واحد (`MidEnginesTest`)؛ CI موفق؛ اعتبارسنجی runtime روی دستگاه انجام‌نشده است. |
| 4 از 6 | جدول جریان سفارش و سوئیچ نمایش | پیاده‌سازی شده (`FlowTablePresentation.kt`، `FlowOrderScreen.kt`) و تست واحد (`FlowTablePresentationTest`)؛ CI موفق؛ اعتبارسنجی دیداری روی دستگاه/شبیه‌ساز باز است. |
| 5 از 6 | بلوک‌ها، ذخیره‌سازی، امروز و آرشیو | پیاده‌سازی در کد موجود است: اتصال Scheduler به Outbox، درین و commit، خواننده‌های امروز/آرشیو، نگهداری ۲۰ روز دارای داده و UI تایم‌لاین امروز/آرشیو با ۲ یا ۴ ردیف (جزئیات و شواهد در بخش 2026-12-17). CI موفق؛ اعتبارسنجی runtime/دیداری روی دستگاه و سیاست‌های باز 5-B1 (retry، backpressure، disk-full، مدیریت اضطراری) تأییدنشده باقی است. |
| 6 از 6 | جدول تب پول هوشمند و سوئیچ آن | پیاده‌سازی شده در کد (`SmartMoneyTableScreen` و `projectSmartMoneyTableRows`، سوئیچ «کوتاه/میانی»)؛ تست واحد و CI موفق؛ اعتبارسنجی دیداری روی دستگاه باز است. |

## جریان‌های کاری فنی مستقل (خارج از شماره مراحل محصول)

### Connection Recovery و چرخه عمر سرویس
- پیاده‌سازی در commitهای ثبت‌شده در بخش تاریخی انجام شده است.
- آخرین اصلاح lifecycle race در commit `20b18fc4ee53ef631e65eca922a7a42ac167098b` ثبت و در بازبینی کد تأیید شده است.
- CI شاخه `lewis` که این کد را نیز شامل می‌شود موفق بوده است (run `49926679109`)؛ با این حال آزمون اختصاصی runtime/دستگاه برای Connection Recovery همچنان انجام‌نشده است.
- محدودیت Android 15+ برای سهمیه Foreground Service از نوع dataSync پذیرفته شده است؛ دور زدن سهمیه یا تضمین اجرای دائمی پس‌زمینه در دامنه نیست.

### سایر جریان‌های کاری فنی ادغام‌شده در `lewis` (تا 2026-12-17)
- کدهای پایدار هشدار (ADR-009، شاخه سابق `b8`) در `lewis` ادغام شد؛ نمایش کد در بنر/تاریخچه/اعلان و شرح کدها در تب Help.
- صفحه مستقل «پزشک برنامه» و تاریخچه ۷ روزه عیب‌یابی (ADR-010، شاخه سابق `b9`) در `lewis` ادغام شد.
- تاریخچه هشدارها در Room ذخیره می‌شود و ۲۰ روز نگه داشته می‌شود؛ امکان مرور بین تاریخ‌های نگهداری‌شده در صفحه تاریخچه.
- نمودار تاریخچه روزانه حجم صف در تب «رصد صف» اضافه شد (جریان کاری مستقل؛ تصمیم مالک 2026-12-17: رفتار فعلی تأیید شد، از فهرست خارج از محدوده در `Claud.md` حذف و در `DECISIONS.md` ثبت شد).
- نوار وضعیت فشرده TSETMC، تازه‌سازی ۲۴ساعته تقویم کاری از اینترنت هنگام اجرای سرویس، ذخیره/بازیابی snapshot مانیتور، حفظ سطوح دفتر سفارش در به‌روزرسانی‌های ناقص، حذف گیت‌های after-hours (12-12)، و ساخت/آپلود APK ریلیز امضاشده در CI اضافه شده‌اند.

## وضعیت تصمیم‌ها و اسناد
- `Claud.md` مرجع نیازمندی محصول و ترتیب شش مرحله است.
- `DECISIONS.md` مرجع تصمیم‌های مصوب و موارد باز است؛ ADR-004 معماری ذخیره‌سازی و ADR-005 سیاست ظرفیت را تعیین می‌کنند.
- `AGENTS.md` نقش‌ها، قواعد اجرا، بازبینی مستقل و محدودیت Build/Test را تعیین می‌کند.
- ADR-003 دیگر یک پیشنهاد کاملاً pending نیست: بخش‌های غیرمتعارض حفظ و بخش‌های ذخیره‌سازی/ظرفیت آن به‌ترتیب با ADR-004/005 جایگزین شده‌اند.
- ADR-009 و ADR-010 اکنون در `lewis` ادغام شده‌اند؛ وضعیت آن‌ها در `DECISIONS.md` در 2026-12-17 به‌روز شد.
- سقف هم‌زمانی درخواست: تصمیم مالک 2026-12-17 سقف 10 است (`MarketDataRequestCoordinator.MAX_CONCURRENT_REQUESTS`، commit `0ab789f`)؛ متن ADR-007 در `DECISIONS.md` با همین مقدار اصلاح شد.
- رفتار «خودکار» و «رصد روشن» همچنان باز است و نباید بدون تأیید مالک فرض شود.

## قاعده اجرای اعتبارسنجی
تا تکمیل هر شش مرحله محصول، Build و Test جدید اجرا نشود؛ CIها و آزمون‌های قبلی فقط شواهد تاریخی هستند. تغییر این قاعده فقط با دستور صریح جدید مالک مجاز است.


## بازبینی Gate و Reset روزانه — 2026-12-03

- چرخه عمر سیگنال `drained` اصلاح شد: در transition از صفر به یک چرخه، Deferred تازه ساخته می‌شود و فقط transition از یک به صفر همان Deferred را تکمیل می‌کند.
- Gate فقط محدوده synchronous محاسبه Short و Mid متناظر را محافظت می‌کند. انتظار اتصال، درخواست‌های API و await دریافت داده پیش از ورود به Gate انجام می‌شوند.
- روز معاملاتی و تاریخ جلالی تهران پیش از انتظار اتصال، بلافاصله پیش از درخواست API و پس از دریافت داده دوباره بررسی می‌شوند.
- Flow و Smart Money همچنان leaseهای موازی می‌گیرند؛ Reset admission را می‌بندد و تا پایان همه leaseهای فعال منتظر می‌ماند.
- drain/reset/finalization پس از بسته‌شدن admission در `NonCancellable` تکمیل می‌شود. شکست واقعی Reset، Gate را بسته نگه می‌دارد و تاریخ فعال را ثبت نمی‌کند.
- Reset همچنان فقط چهار State موتورهای Singleton را پاک می‌کند؛ `ShortEngineHistoryStore`، Room، Outbox و آرشیو تغییر نمی‌کنند.
- تست‌های واحد جدید برای انتظار Reset در برابر چرخه فعال، ساخت Deferred در چرخه‌های متوالی، اجرای موازی Flow/Smart Money و fail-closed بودن شکست Reset افزوده شدند.
- Build و Test طبق دستور مالک اجرا نشدند. اعتبارسنجی کامپایل و اجرای تست‌ها همچنان باقی است.


## اصلاح کرش شروع DataSyncService — 2026-12-04

- علت: فیلد `shortEngineScheduler` به‌صورت eager ساخته می‌شد و هنگام ارزیابی آرگومان `archiveOutboxQueues`، lazy مربوط به صف آرشیو را پیش از اتصال Context سرویس فعال می‌کرد؛ در نتیجه `ArchiveDatabase.getInstance(this)` با `applicationContext` تهی فراخوانی می‌شد.
- اصلاح: ساخت `ShortEngineScheduler` نیز به `lazy(SYNCHRONIZED)` منتقل شد تا نخستین دسترسی آن در `startPolling()`، پس از اجرای `onCreate()`، اتفاق بیفتد.
- فایل اجرایی تغییرکرده: `core/src/main/java/ir/miaad/optionheatmap/core/service/DataSyncService.kt`.
- Commit اصلاح: `ae14569dd065199f8fcb7d5c26069543a2c00703`.
- Build و Test اجرا نشدند؛ طبق محدودیت ثبت‌شده پروژه تا تکمیل شش مرحله محصول، اجرای جدید آن‌ها مجاز نیست. بنابراین اصلاح در مخزن ثبت شده، اما نتیجه اجرای واقعی روی دستگاه هنوز تأیید نشده است.


## جریان کاری فنی مستقل — جایگزینی گزارش تشخیصی ۳۶ ساعته

- سیستم قدیمی تک‌فایلی با سقف ۲ مگابایت با ثبت فایل‌های ساعتی و پنجره شناور ۳۶ ساعته جایگزین شد.
- گزارش خروجی فقط رویدادهای داخل بازه ۳۶ ساعت اخیر را شامل می‌شود و خلاصه تعداد رویدادها بر اساس سطح و بخش را نیز دارد.
- لاگ قدیمی و فایل پشتیبان قبلی هنگام اولین راه‌اندازی به قالب جدید منتقل می‌شوند؛ این مهاجرت برای حفظ داده‌های موجود است، نه ادامه سیستم قدیمی.
- پوشش ثبت رویدادها شامل چرخه عمر برنامه و سرویس، دریافت API، وضعیت اتصال، واچ‌لیست، تنظیمات، هشدارها، موتورهای کوتاه و میانی، Reset روزانه، آرشیو و رابط کاربری است.
- خطاهای کنترل‌نشده همراه با نام Thread و Stack Trace ثبت می‌شوند.
- فاصله‌های دقیقه‌ای فاقد خروجی موفق موتور و شکست‌های enqueue/commit آرشیو با جزئیات روز، دقیقه، نماد و نوع موتور ثبت می‌شوند.
- تغییرات روی شاخه مستقل `diagnostics-replacement` انجام شده‌اند؛ تنظیمات Build/Release مختص شاخه `b7` منتقل نشده‌اند.
- اعتبارسنجی CI در run [47796327386](https://github.com/Miaadzp/convert-opt/actions/runs/47796327386) موفق شد: `testDebugUnitTest` و `assembleDebug` هر دو موفق‌اند.
- این CI کامپایل و آزمون‌های واحد موجود را تأیید می‌کند؛ آزمون runtime روی دستگاه و آزمون ۳۶ ساعت واقعی هنوز اجرا نشده‌اند.


## جریان کاری فنی مستقل — کدهای معرف هشدارها
- شاخه `b8` از سرشاخه `lewis` در commit مبنا `bb52ec4b462e28db86c21cf259cf867c11b44022` ساخته شد.
- کامپوننت `AlertCatalog` و مدل `AlertCode` اضافه شدند؛ هفت کد مورد تأیید مالک به موتور هشدار متصل شدند.
- نمایش کد به بنر هشدار، تاریخچه و اعلان اندروید اضافه شد؛ تب `Help` در تنظیمات شرح کدها را نمایش می‌دهد.
- تاریخچه قدیمی بدون کد، هنگام بازیابی به کد متناظر نگاشت می‌شود.
- آزمون اختصاصی کدها اضافه شد.
- CI نهایی در run `47812093820` موفق شد: `testDebugUnitTest`، `assembleDebug` و `assembleRelease`.
- کلید امضای انتشار در CI آماده و اعتبارسنجی شد؛ artifact با نام `app-release-signed` ساخته شد. بلوک امضای APK نیز با شناسه طرح امضای v2 مشاهده شد.
- آزمون نصب و رفتار واقعی روی دستگاه هنوز توسط مالک انجام نشده است.
- تغییرات هنوز با شاخه `lewis` ادغام نشده‌اند.


## پزشک برنامه — جریان کاری فنی مستقل

- مالک، صفحه مستقل «پزشک برنامه» را به‌جای پنجره کوچک وضعیت انتخاب کرد.
- دامنه عیب‌یابی مصوب جامع است: اتصال، سرویس، دریافت داده و نمادها، چهار موتور، تقویم، صف و ظرفیت آرشیو و خطاهای داخلی.
- سوابق ساختاریافته تا ۷ روز نگهداری می‌شوند؛ لاگ فنی خام با سیاست ۳۶ ساعته قبلی جدا باقی می‌ماند.
- پیاده‌سازی اولیه شامل صفحه مستقل، ثبت تغییر وضعیت مشکلات، زمان شروع/آخرین مشاهده/رفع، تاریخچه هفت‌روزه، بررسی ظرفیت و شمارنده چهار صف آرشیو، و ثبت خطاهای داخلی از مسیر DiagnosticLog است.
- تغییر خاموش‌بودن رصد: در این وضعیت فقط رویداد «رصد خاموش است» به‌عنوان وضعیت فعلی ثبت می‌شود و هشدارهای زنده اجزا تولید نمی‌شوند.
- وضعیت پیاده‌سازی: کد آماده ثبت روی شاخه b9 است؛ Build و Test پس از ثبت از طریق CI خودکار اجرا خواهند شد. تا دریافت نتیجه CI، کامپایل و آزمون تأییدشده محسوب نمی‌شود.


## هم‌ترازی اسناد با کد واقعی — 2026-12-17

این بخش نتیجه بررسی مستقیم فایل‌های شاخه `lewis` در commit `6a6d18e` است. بررسی صرفاً با خواندن کد، اسناد و نتایج GitHub Actions انجام شد؛ Build/Test محلی اجرا نشد (طبق محدودیت بخش 10 AGENTS.md).

### شواهد CI و مخزن
- آخرین CI برای HEAD فعلی: run `49926679109` (workflow «Build APK»، شاخه `lewis`، commit `6a6d18e`) — موفق؛ شامل `testDebugUnitTest`، `assembleDebug`، آپلود APK دیباگ و (در صورت وجود secretها) ساخت/آپلود APK ریلیز امضاشده.
- گام‌های شبیه‌ساز/اسکرین‌شات اندروید که در commitهای `c386871` و `c2f19f0` به CI اضافه شده بود، با commit `6a6d18e` حذف شد.
- PR `#8` («Add Android storage regression tests»، شاخه `lewis-tests`) همچنان باز و Draft است.
- درخت کاری تمیز و همگام با `origin/lewis` بود؛ همه تغییرات این بخش صرفاً مستندات‌اند.

### مرحله 4 — جدول جریان سفارش و سوئیچ نمایش: پیاده‌سازی موجود
- `feature-flow-smart/.../FlowOrderScreen.kt`: سوئیچ «کوتاه / کوتاه و میانی»؛ دو ردیف در حالت کوتاه و چهار ردیف (جریان سفارش میانی، جریان سفارش کوتاه، پول هوشمند کوتاه، پول هوشمند میانی) در حالت ترکیبی؛ دکمه راهنما با متن هماهنگ.
- `FlowTablePresentation.kt`: `projectFlowTableRows` (فقط نمادهای فعال واچ‌لیست به ترتیب)، `flowTableCellTones` (رنگ هر سلول فقط از نتیجه همان بازه؛ آستانه‌های کوتاه 2.2 و 2.0، آستانه‌های میانی ±3)، `OrderFlowViewMode`.
- تست‌ها: `feature-flow-smart/src/test/.../FlowTablePresentationTest.kt`، `ArchiveTimelineModeTest.kt`، `ArchiveCellPresentationTest.kt`.

### مرحله 5 — بلوک‌ها، ذخیره‌سازی، امروز و آرشیو: پیاده‌سازی موجود
- ثبت مشاهده‌ها: `ShortEngineScheduler` پس از نتیجه موفق هر موتور، جفت مشاهده کوتاه+میانی را با `ArchiveOutboxQueues` وارد Outbox می‌کند (commit `b728c8b` و اصلاحات بعدی)؛ هیچ درخواست شبکه‌ای اضافه نشده است.
- درین و ذخیره‌سازی: `DataSyncService` هم `ArchiveOutboxDrainWorker` را اجرا می‌کند (`ArchiveOutboxQueues`، `ArchiveStorage`، `ArchiveOutboxCapacity`، سیاست‌های ADR-004/005).
- خواندن: `ArchiveReadRepository` با `ArchiveTodayReader` (ردیف‌های نمادهای فعال واچ‌لیست + بلوک‌های ذخیره‌شده امروز؛ `reconcileDay` در هر خواندن تا مرز روز از دست‌رفته هم پوشش داده شود)، `ArchiveHistoryReader` (تاریخ‌های `ARCHIVED` دارای داده)، `ArchiveBlockReader` (خواندن روز در یک تراکنش).
- زمان و نگهداری: `ArchiveTimePolicy` بازه `08:45` تا `13:01` (۲۵۶ دقیقه) به وقت تهران؛ `ArchiveRetentionPolicy.MAX_DAYS_WITH_DATA = 20` بر اساس روزهای دارای داده ذخیره‌شده.
- UI: `ArchiveTimelineScreen` — «امروز» با تازه‌خوانی هر 10 ثانیه، دیالوگ انتخاب تاریخ برای «آرشیو»، ثبت جزئیات سلول با لمس (جزئیات امتیاز/قیمت)، رنگ‌بندی و عرض سلول‌ها مطابق v2.9؛ در حالت آرشیو جدول عددی پنهان است و فقط برچسب نماد/موتور و بلوک‌ها می‌ماند؛ سوئیچ ۲ یا ۴ ردیف در آرشیو هم اعمال می‌شود.
- تست‌های مرتبط: `ArchiveTimePolicyTest`، `ArchiveDiagnosticsRepositoryTest`، `ShortEngineHistoryStoreTest`، `ShortEngineDailyCoordinatorTest`، `ArchiveTimelineModeTest`، `ArchiveCellPresentationTest`.
- باقی‌مانده (بدون تغییر نسبت به اسناد): اعتبارسنجی runtime/دیداری روی دستگاه واقعی؛ سیاست‌های باز 5-B1 (retry نوشتن DB، backpressure در خطای ذخیره پایدار، disk-full، مدیریت اضطراری).

### مرحله 6 — جدول تب پول هوشمند و سوئیچ آن: پیاده‌سازی موجود
- `SmartMoneyTableScreen` در `FlowOrderScreen.kt`: جدول پول هوشمند با سوئیچ «کوتاه / میانی»؛ در حالت کوتاه ستون‌های قیمت، امتیاز، سیگنال، صف، جذب، قدرت، خالص حقیقی، خالص حقوقی، نشانه و نماد؛ در حالت میانی ستون‌های حقیقی ۶۰د، حقوقی ۶۰د، قدرت ۳۰د، VOI ۳۰د، نمونه‌ها و نماد؛ بدون بلوک زمانی و با راهنمای رنگ.
- `projectSmartMoneyTableRows` در `FlowTablePresentation.kt` (فقط نمادهای فعال به ترتیب واچ‌لیست) و تست `FlowTablePresentationTest`.
- اتصال تب در `AppShell.kt` (تب اندیس 3) با `SmartMoneyViewMode` مستقل.

### جریان‌های کاری فنی و تغییرات کد پس از 2026-12-03 (از commitها)
- 12-04: `ae14569` رفع کرش شروع `DataSyncService`؛ بسته `archive` (enqueue اتمیک/تلاش مجدد، مدل‌های خواندن، درین Outbox، مسیرهای خواندن امروز/آرشیو، خواندن تک‌تراکنشی روز).
- 12-05: `65221ef` ادغام UI تایم‌لاین v2.9؛ `6714a31` یکپارچه‌سازی جدول جریان و تایم‌لاین امروز؛ `7aef7e8`/`43bc215`/`24129d9` جدول مستقل پول هوشمند و تست‌ها؛ `454f1d4` نمایش تایم‌لاین امروز در تب جریان سفارش؛ `667bea4` محدودکردن تلاش‌های enqueue آرشیو به ۳؛ `e75e0a7`/`3c20097`/`4a6a67e` تطبیق سلول‌های آرشیو با v2.9 و تست‌ها.
- 12-06: `46913e5`/`85b48eb`/`5465f69`/`bc35eba`/`68920fc` ساخت و امضای APK ریلیز در CI با کلید پایدار.
- 12-07: `bb52ec4` جایگزینی لاگ تشخیصی قدیمی با گزارش‌های ۳۶ ساعته؛ `3941260` کدهای پایدار هشدار و کاتالوگ Help (ADR-009)؛ `b158b82`/`5d1b2c0`/`3dd7ec2` اصلاحات سازگاری/نمایش؛ `bd7f107` به‌روزرسانی تقویم ۱۴۰۵؛ ادغام PRهای `#3` و `#4`.
- 12-08: `350a03a`/`82005bd`/`2b9c536` افزودن گیت‌های تازگی معامله و سیاست after-hours/تعطیلات؛ `9438818`/`0392f48`/`1a2aef9` درخواست یک بار ریفرش اولیه هنگام شروع سرویس/ورود برنامه؛ `666351d`/`4121f99`/`4ed5ff8` ماندگاری و بازیابی snapshot مانیتور در Room؛ `a108b0e`/`9780109`/`b083889`/`f89c91b`/`d123c95` حفظ سطوح دفتر سفارش در پاسخ‌های ناقص و تست‌ها؛ `bc00397` پایان جلسه بازار 13:00.
- 12-11: `4a865e2` و اصلاحات بعدی: صفحه پزشک برنامه و تاریخچه ۷ روزه (ADR-010)؛ `56ad78e`/`051a5ec`/`47106b8`/`2dba8da` تازه‌سازی تقویم کاری هنگام شروع سرویس و هر ۲۴ ساعت؛ `a19af61`/`7cde548`/`13d370f`/`56ad78e` بازطراحی نوار وضعیت با جزئیات سلامت.
- 12-12: `0ab789f` افزایش سقف هم‌زمانی درخواست‌های TSETMC به 10؛ `005bccd` و `0343b46` حذف فیلتر/گیت after-hours از موتورهای کوتاه و `MonitorDataStore` (رفتار فعلی: چرخه‌های موتور فقط در روز معاملاتی اجرا می‌شوند)؛ `33b607f`/`9a000b5`/`59a4c82` نوار وضعیت Lewis؛ اصلاحات تشخیص‌گر آرشیو (`c4b3937`، `5aec772`، `3d53ab4`، `7eeceff`، `f878ee3`، `b2ccc1f`، `b4e5546`)؛ `1a996c9` آیکون لانچر.
- 12-17: `9e65a81`/`28dd14b`/`e9a34e5`/`4bb9296`/`c51327b`/`17fc311`/`b638efb` ذخیره تاریخچه هشدارها در Room با نگهداری ۲۰ روزه و مرور بین تاریخ‌ها؛ `1985ac3` نمودار تاریخچه روزانه حجم صف + تست `QueueChartSamplingPolicyTest`؛ `c386871`/`c2f19f0` افزودن و `6a6d18e` حذف شبیه‌ساز از CI.

### تفاوت‌ها/ابهام‌های هم‌ترازشده — تصمیم‌های مالک 2026-12-17
1. **سقف هم‌زمانی درخواست (تأییدشده):** سقف 10 تأیید شد؛ `MAX_CONCURRENT_REQUESTS = 10` (commit `0ab789f`) مرجع است و متن ADR-007 با همین مقدار اصلاح شد.
2. **رفتار after-hours (تأییدشده):** رفتار فعلی کد تأیید شد: چرخه‌های موتور فقط در روز معاملاتی اجرا می‌شوند و گیت‌های افزوده‌شده در 12-08 (`350a03a`، `82005bd`، `2b9c536`) که با `005bccd` و `0343b46` حذف شدند، بازگردانده نمی‌شوند. کامنت قدیمی داخل `DataSyncService` دربارهٔ «فقط نمادهای معامله‌شده در ۵ دقیقه اخیر» طبق دامنهٔ مستندات‌محور دست‌نخورده ماند و فقط در همین سند یادآوری شد.
3. **نمودار تاریخچه صف (تأییدشده):** رفتار فعلی کد تأیید شد؛ این مورد از بند ۱۲ «خارج از محدوده» در `Claud.md` حذف و در `DECISIONS.md` به‌عنوان قابلیت تأییدشده ثبت شد.
4. **موارد باز قدیمی:** رفتار «خودکار» و «رصد روشن» و اعتبارسنجی دستگاه واقعی همچنان باز است؛ مالک در 2026-12-17 اعلام کرد فعلاً اولویت نیست و نباید بدون تأیید بعدی فرض شود.
