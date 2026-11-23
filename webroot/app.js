/* Simple Ram and Cache Cleaner - WebUI logic (by MaveYusril)
   Talks to the root manager through the `ksu` JS interface (KernelSU WebUI API).
   Opened in a normal browser it runs in demo mode with fake data. */
(() => {
'use strict';

const ID = 'simple_ram_cleaner';
const MOD = '/data/adb/modules/' + ID;
const DATA = '/data/adb/simple_ram_cleaner';
const WL_FILE = DATA + '/whitelist.txt';
const CFG_FILE = DATA + '/config.prop';
const PKG_RE = /^[A-Za-z0-9_.]+$/;
const hasKsu = typeof ksu !== 'undefined';

const $ = (s, r = document) => r.querySelector(s);
const $$ = (s, r = document) => [...r.querySelectorAll(s)];

/* ---------------- i18n ---------------- */
const LANGS = [
  { code: 'en', name: 'English (US)' },
  { code: 'id', name: 'Bahasa Indonesia' },
  { code: 'zh', name: '中文（简体）' },
  { code: 'ru', name: 'Русский' },
  { code: 'hi', name: 'हिन्दी (India)' },
  { code: 'es', name: 'Español' }
];

const I18N = {
  en: {
    byline: 'by MaveYusril', refresh: 'Refresh', language: 'Language', lang_title: 'Language',
    nav_clean: 'Cleaner', nav_wl: 'Whitelist',
    ram_usage: 'RAM Usage', mem_used: '{0} used of {1}', mem_avail: 'Available: {0}', mem_swap: 'Swap Used: {0}',
    dev_title: 'Device Information', dev_name: 'Device Name', dev_chipset: 'Chipset', dev_ram: 'RAM',
    dev_storage: 'ROM Storage Capacity', dev_android: 'Android Version', unknown: 'Unknown', storage_free: '{0} free',
    sec_clean: 'Clean',
    kill_title: 'Kill Apps', kill_desc: 'Apps are temporarily stopped, but they can run again later.\n(Add apps to the whitelist so they aren\'t stopped).', kill_btn: 'Kill Apps',
    force_title: 'Kill & Force Stop Apps',
    force_desc: 'Apps remain stopped until the device restarts or you open the app manually.\n(Notifications for stopped apps will be delayed; use the whitelist so apps aren\'t stopped and their notifications aren\'t delayed).',
    force_btn: 'Kill & Force Stop Apps',
    cache_title: 'Clear Apps Cache',
    cache_desc: 'Deletes the cache files of every app, including whitelisted ones, to free up storage. Accounts and app data are not removed.',
    cache_btn: 'Clear Cache',
    sec_options: 'Options',
    opt_drop: 'Drop caches', opt_drop_d: 'Also clear the page cache after cleaning RAM',
    opt_sys: 'Include updated system apps', opt_sys_d: 'Apps like Chrome or YouTube. Core system components always stay protected.',
    auto_title: 'Always protected',
    auto_desc: 'The app in front, launcher, keyboard, accessibility services, notification listeners and root manager are never touched.',
    last_run: 'Last run', stat_killed: 'Cleaned', stat_prot: 'Protected', stat_freed: 'Freed',
    avail_change: 'Available RAM {0} → {1}', storage_change: 'Free Storage {0} → {1}', show_log: 'Show Log',
    cleaning_kill: 'Killing apps…', cleaning_force: 'Force stopping apps…', cleaning_cache: 'Clearing cache…',
    cleaning_wait: 'Please wait, this can take a few seconds.',
    done_toast: 'Done. {0} apps cleaned.', done_cache_toast: 'Cache cleared for {0} apps.', fail_toast: 'Cleaning failed. Check the log.',
    confirm_title: 'Force stop all apps?',
    confirm_body: 'Every app outside your whitelist will be force stopped. Their alarms and scheduled jobs are cancelled and notifications may pause until you open them again. Add the apps you need to the whitelist first.',
    confirm_skip: "Don't ask again", cancel: 'Cancel', confirm_go: 'Force stop',
    search_ph: 'Search apps', f_user: 'User', f_system: 'System', f_wl: 'Protected', f_all: 'All',
    loading_apps: 'Loading apps…', no_apps: 'No apps found',
    wl_hint: 'Switched-on apps are skipped by the cleaner.', wl_count: '{0} protected',
    sec_gfx: 'Graphics',
    dev_gpu: 'GPU',
    dev_render: 'Render Engine',
    rnd_title: 'Render Engine',
    rnd_desc: 'Choose how the system draws the interface. Changes fully apply after a reboot.',
    rnd_btn: 'Change Render Engine',
    rnd_default: 'Default',
    rnd_custom: 'Custom',
    rnd_apply_title: 'Apply {0}?',
    rnd_apply_body: 'The setting is saved and fully applied after a reboot. If the device cannot finish booting with it, the module switches back to Default on the next boot.',
    rnd_angle_note: 'ANGLE only works if your ROM includes the ANGLE driver.',
    apply: 'Apply',
    rnd_saved: 'Saved. Reboot to apply fully.',
    rnd_reboot_title: 'Reboot now?',
    rnd_reboot_body: 'The new render engine is fully active after a reboot.',
    later: 'Later',
    reboot: 'Reboot',
    rnd_fail: 'Could not apply the render engine.',
    save_fail: 'Could not save. Is the module installed?'
  },
  id: {
    byline: 'oleh MaveYusril', refresh: 'Muat ulang', language: 'Bahasa', lang_title: 'Bahasa',
    nav_clean: 'Pembersih', nav_wl: 'Whitelist',
    ram_usage: 'Penggunaan RAM', mem_used: '{0} terpakai dari {1}', mem_avail: 'Tersedia: {0}', mem_swap: 'Swap terpakai: {0}',
    dev_title: 'Informasi Perangkat', dev_name: 'Nama Perangkat', dev_chipset: 'Chipset', dev_ram: 'RAM',
    dev_storage: 'Kapasitas Penyimpanan ROM', dev_android: 'Versi Android', unknown: 'Tidak diketahui', storage_free: '{0} kosong',
    sec_clean: 'Bersihkan',
    kill_title: 'Kill apps', kill_desc: 'Aplikasi dihentikan sementara, tetapi dapat berjalan lagi nanti.\n(Tambahkan aplikasi ke whitelist agar tidak dihentikan).', kill_btn: 'Kill apps',
    force_title: 'Kill & force stop',
    force_desc: 'Aplikasi tetap berhenti sampai perangkat dihidupkan ulang atau kamu membuka aplikasinya secara manual.\n(Notifikasi aplikasi yang dihentikan akan tertunda; gunakan whitelist agar aplikasi tidak dihentikan dan notifikasinya tidak tertunda).',
    force_btn: 'Kill & force stop',
    cache_title: 'Hapus cache aplikasi',
    cache_desc: 'Menghapus file cache semua aplikasi, termasuk yang ada di whitelist, untuk melapangkan penyimpanan. Akun dan data aplikasi tidak dihapus.',
    cache_btn: 'Hapus cache',
    sec_options: 'Opsi',
    opt_drop: 'Drop caches', opt_drop_d: 'Bersihkan juga page cache setelah membersihkan RAM',
    opt_sys: 'Sertakan aplikasi sistem yang ter-update', opt_sys_d: 'Contoh: Chrome atau YouTube. Komponen inti sistem tetap dilindungi.',
    auto_title: 'Selalu dilindungi',
    auto_desc: 'Aplikasi yang sedang dibuka, launcher, keyboard, layanan aksesibilitas, notification listener, dan manager root tidak akan disentuh.',
    last_run: 'Proses terakhir', stat_killed: 'Dibersihkan', stat_prot: 'Dilindungi', stat_freed: 'Dibebaskan',
    avail_change: 'RAM tersedia {0} → {1}', storage_change: 'Penyimpanan kosong {0} → {1}', show_log: 'Lihat log',
    cleaning_kill: 'Menghentikan aplikasi…', cleaning_force: 'Force stop aplikasi…', cleaning_cache: 'Menghapus cache…',
    cleaning_wait: 'Mohon tunggu, bisa beberapa detik.',
    done_toast: 'Selesai. {0} aplikasi dibersihkan.', done_cache_toast: 'Cache {0} aplikasi dihapus.', fail_toast: 'Gagal membersihkan. Periksa log.',
    confirm_title: 'Force stop semua aplikasi?',
    confirm_body: 'Semua aplikasi di luar whitelist akan di-force stop. Alarm dan jadwal tugasnya dibatalkan, dan notifikasi bisa berhenti sampai aplikasinya dibuka lagi. Masukkan aplikasi yang kamu butuhkan ke whitelist dulu.',
    confirm_skip: 'Jangan tanya lagi', cancel: 'Batal', confirm_go: 'Force stop',
    search_ph: 'Cari aplikasi', f_user: 'Pengguna', f_system: 'Sistem', f_wl: 'Dilindungi', f_all: 'Semua',
    loading_apps: 'Memuat aplikasi…', no_apps: 'Aplikasi tidak ditemukan',
    wl_hint: 'Aplikasi yang diaktifkan akan dilewati oleh pembersih.', wl_count: '{0} dilindungi',
    sec_gfx: 'Grafis',
    dev_gpu: 'GPU',
    dev_render: 'Render engine',
    rnd_title: 'Render engine',
    rnd_desc: 'Pilih cara sistem menggambar tampilan. Perubahan berlaku penuh setelah reboot.',
    rnd_btn: 'Ubah render engine',
    rnd_default: 'Default',
    rnd_custom: 'Kustom',
    rnd_apply_title: 'Terapkan {0}?',
    rnd_apply_body: 'Pengaturan disimpan dan berlaku penuh setelah reboot. Jika perangkat gagal selesai booting, module otomatis kembali ke Default pada boot berikutnya.',
    rnd_angle_note: 'ANGLE hanya bekerja jika ROM kamu menyertakan driver ANGLE.',
    apply: 'Terapkan',
    rnd_saved: 'Tersimpan. Reboot agar berlaku penuh.',
    rnd_reboot_title: 'Reboot sekarang?',
    rnd_reboot_body: 'Render engine baru aktif penuh setelah reboot.',
    later: 'Nanti',
    reboot: 'Reboot',
    rnd_fail: 'Gagal menerapkan render engine.',
    save_fail: 'Gagal menyimpan. Apakah module terpasang?'
  },
  zh: {
    byline: '作者：MaveYusril', refresh: '刷新', language: '语言', lang_title: '语言',
    nav_clean: '清理', nav_wl: '白名单',
    ram_usage: '内存使用', mem_used: '已用 {0} / 共 {1}', mem_avail: '可用：{0}', mem_swap: '已用交换空间：{0}',
    dev_title: '设备信息', dev_name: '设备名称', dev_chipset: '芯片组', dev_ram: '内存',
    dev_storage: '机身存储容量', dev_android: '安卓版本', unknown: '未知', storage_free: '剩余 {0}',
    sec_clean: '清理',
    kill_title: '结束应用', kill_desc: '应用会被暂时停止，之后仍可再次运行。\n（将应用加入白名单，以免被停止）。', kill_btn: '结束应用',
    force_title: '结束并强制停止',
    force_desc: '应用会一直保持停止，直到设备重启或你手动打开该应用。\n（已停止应用的通知会被延迟；使用白名单可避免应用被停止，通知也不会被延迟）。',
    force_btn: '结束并强制停止',
    cache_title: '清除应用缓存',
    cache_desc: '删除所有应用（包括白名单中的应用）的缓存文件以释放存储空间。不会删除账号或应用数据。',
    cache_btn: '清除缓存',
    sec_options: '选项',
    opt_drop: '清理页面缓存（Drop caches）', opt_drop_d: '清理内存后同时清除页面缓存',
    opt_sys: '包含已更新的系统应用', opt_sys_d: '例如 Chrome 或 YouTube。核心系统组件始终受保护。',
    auto_title: '始终受保护',
    auto_desc: '前台应用、桌面启动器、输入法、无障碍服务、通知监听器和 Root 管理器不会被触及。',
    last_run: '上次运行', stat_killed: '已清理', stat_prot: '受保护', stat_freed: '已释放',
    avail_change: '可用内存 {0} → {1}', storage_change: '可用存储 {0} → {1}', show_log: '查看日志',
    cleaning_kill: '正在结束应用…', cleaning_force: '正在强制停止应用…', cleaning_cache: '正在清除缓存…',
    cleaning_wait: '请稍候，可能需要几秒钟。',
    done_toast: '完成，已清理 {0} 个应用。', done_cache_toast: '已清除 {0} 个应用的缓存。', fail_toast: '清理失败，请查看日志。',
    confirm_title: '强制停止所有应用？',
    confirm_body: '白名单之外的所有应用都将被强制停止。它们的闹钟和计划任务会被取消，通知可能暂停，直到你再次打开它们。请先把需要的应用加入白名单。',
    confirm_skip: '不再询问', cancel: '取消', confirm_go: '强制停止',
    search_ph: '搜索应用', f_user: '用户', f_system: '系统', f_wl: '受保护', f_all: '全部',
    loading_apps: '正在加载应用…', no_apps: '未找到应用',
    wl_hint: '开启的应用将被清理程序跳过。', wl_count: '{0} 个受保护',
    sec_gfx: '图形',
    dev_gpu: 'GPU',
    dev_render: '渲染引擎',
    rnd_title: '渲染引擎',
    rnd_desc: '选择系统绘制界面的方式。更改在重启后完全生效。',
    rnd_btn: '更改渲染引擎',
    rnd_default: '默认',
    rnd_custom: '自定义',
    rnd_apply_title: '应用 {0}？',
    rnd_apply_body: '设置将被保存，重启后完全生效。如果设备无法使用该设置完成启动，模块会在下次启动时自动切换回默认。',
    rnd_angle_note: '仅当你的 ROM 包含 ANGLE 驱动时 ANGLE 才有效。',
    apply: '应用',
    rnd_saved: '已保存，重启后完全生效。',
    rnd_reboot_title: '现在重启？',
    rnd_reboot_body: '新的渲染引擎在重启后完全生效。',
    later: '稍后',
    reboot: '重启',
    rnd_fail: '无法应用渲染引擎。',
    save_fail: '保存失败，模块是否已安装？'
  },
  ru: {
    byline: 'автор: MaveYusril', refresh: 'Обновить', language: 'Язык', lang_title: 'Язык',
    nav_clean: 'Очистка', nav_wl: 'Белый список',
    ram_usage: 'Использование ОЗУ', mem_used: 'Занято {0} из {1}', mem_avail: 'Доступно: {0}', mem_swap: 'Использовано swap: {0}',
    dev_title: 'Об устройстве', dev_name: 'Название устройства', dev_chipset: 'Чипсет', dev_ram: 'ОЗУ',
    dev_storage: 'Объём встроенной памяти', dev_android: 'Версия Android', unknown: 'Неизвестно', storage_free: 'свободно {0}',
    sec_clean: 'Очистка',
    kill_title: 'Завершить приложения', kill_desc: 'Приложения временно останавливаются, но позже могут запуститься снова.\n(Добавьте приложения в белый список, чтобы они не останавливались).', kill_btn: 'Завершить',
    force_title: 'Завершить и остановить принудительно',
    force_desc: 'Приложения остаются остановленными, пока устройство не перезагрузится или вы не откроете приложение вручную.\n(уведомления остановленных приложений будут приходить с задержкой; используйте белый список, чтобы приложения не останавливались, а их уведомления не задерживались).',
    force_btn: 'Завершить и остановить',
    cache_title: 'Очистить кэш приложений',
    cache_desc: 'Удаляет кэш всех приложений, включая приложения из белого списка, и освобождает место. Аккаунты и данные приложений не затрагиваются.',
    cache_btn: 'Очистить кэш',
    sec_options: 'Параметры',
    opt_drop: 'Сброс кэшей (Drop caches)', opt_drop_d: 'Дополнительно очищать page cache после очистки ОЗУ',
    opt_sys: 'Включать обновлённые системные приложения', opt_sys_d: 'Например, Chrome или YouTube. Ключевые компоненты системы всегда защищены.',
    auto_title: 'Всегда защищены',
    auto_desc: 'Приложение на экране, лаунчер, клавиатура, службы специальных возможностей, обработчики уведомлений и root-менеджер не затрагиваются.',
    last_run: 'Последний запуск', stat_killed: 'Очищено', stat_prot: 'Защищено', stat_freed: 'Освобождено',
    avail_change: 'Доступно ОЗУ {0} → {1}', storage_change: 'Свободно места {0} → {1}', show_log: 'Показать журнал',
    cleaning_kill: 'Завершение приложений…', cleaning_force: 'Принудительная остановка…', cleaning_cache: 'Очистка кэша…',
    cleaning_wait: 'Подождите, это может занять несколько секунд.',
    done_toast: 'Готово. Очищено приложений: {0}.', done_cache_toast: 'Кэш очищен у приложений: {0}.', fail_toast: 'Не удалось очистить. Проверьте журнал.',
    confirm_title: 'Остановить все приложения принудительно?',
    confirm_body: 'Все приложения вне белого списка будут остановлены принудительно. Их будильники и запланированные задачи отменятся, а уведомления могут пропадать, пока вы снова их не откроете. Сначала добавьте нужные приложения в белый список.',
    confirm_skip: 'Больше не спрашивать', cancel: 'Отмена', confirm_go: 'Остановить',
    search_ph: 'Поиск приложений', f_user: 'Пользовательские', f_system: 'Системные', f_wl: 'Защищённые', f_all: 'Все',
    loading_apps: 'Загрузка приложений…', no_apps: 'Приложения не найдены',
    wl_hint: 'Приложения с включённым переключателем пропускаются при очистке.', wl_count: 'Защищено: {0}',
    sec_gfx: 'Графика',
    dev_gpu: 'GPU',
    dev_render: 'Графический движок',
    rnd_title: 'Графический движок',
    rnd_desc: 'Выберите, как система рисует интерфейс. Изменения полностью вступят в силу после перезагрузки.',
    rnd_btn: 'Изменить движок',
    rnd_default: 'По умолчанию',
    rnd_custom: 'Своё',
    rnd_apply_title: 'Применить «{0}»?',
    rnd_apply_body: 'Настройка сохранится и полностью применится после перезагрузки. Если устройство не сможет загрузиться с ней, при следующей загрузке модуль вернёт значение по умолчанию.',
    rnd_angle_note: 'ANGLE работает, только если в вашей прошивке есть драйвер ANGLE.',
    apply: 'Применить',
    rnd_saved: 'Сохранено. Перезагрузите устройство для полного применения.',
    rnd_reboot_title: 'Перезагрузить сейчас?',
    rnd_reboot_body: 'Новый движок полностью заработает после перезагрузки.',
    later: 'Позже',
    reboot: 'Перезагрузить',
    rnd_fail: 'Не удалось применить графический движок.',
    save_fail: 'Не удалось сохранить. Модуль установлен?'
  },
  hi: {
    byline: 'लेखक: MaveYusril', refresh: 'रीफ़्रेश', language: 'भाषा', lang_title: 'भाषा',
    nav_clean: 'क्लीनर', nav_wl: 'व्हाइटलिस्ट',
    ram_usage: 'RAM उपयोग', mem_used: '{1} में से {0} उपयोग में', mem_avail: 'उपलब्ध: {0}', mem_swap: 'स्वैप उपयोग: {0}',
    dev_title: 'डिवाइस की जानकारी', dev_name: 'डिवाइस का नाम', dev_chipset: 'चिपसेट', dev_ram: 'RAM',
    dev_storage: 'ROM स्टोरेज क्षमता', dev_android: 'Android वर्शन', unknown: 'अज्ञात', storage_free: '{0} खाली',
    sec_clean: 'सफ़ाई',
    kill_title: 'ऐप्स बंद करें (Kill)', kill_desc: 'ऐप्स अस्थायी रूप से बंद हो जाते हैं, लेकिन बाद में दोबारा चल सकते हैं।\n(ऐप्स को बंद होने से बचाने के लिए उन्हें व्हाइटलिस्ट में जोड़ें)।', kill_btn: 'ऐप्स बंद करें',
    force_title: 'Kill और Force Stop',
    force_desc: 'ऐप्स तब तक बंद रहते हैं जब तक डिवाइस रीस्टार्ट न हो या आप ऐप को मैन्युअली न खोलें।\n(बंद किए गए ऐप्स के नोटिफ़िकेशन देर से आएँगे; ऐप्स को बंद होने से और उनके नोटिफ़िकेशन को देर होने से बचाने के लिए व्हाइटलिस्ट का उपयोग करें)।',
    force_btn: 'Kill और Force Stop',
    cache_title: 'ऐप्स का कैश साफ़ करें',
    cache_desc: 'व्हाइटलिस्ट वाले ऐप्स समेत सभी ऐप्स की कैश फ़ाइलें हटाकर स्टोरेज खाली करता है। अकाउंट या ऐप डेटा नहीं हटता।',
    cache_btn: 'कैश साफ़ करें',
    sec_options: 'विकल्प',
    opt_drop: 'Drop caches', opt_drop_d: 'RAM साफ़ करने के बाद पेज कैश भी साफ़ करें',
    opt_sys: 'अपडेटेड सिस्टम ऐप्स शामिल करें', opt_sys_d: 'जैसे Chrome या YouTube। मुख्य सिस्टम कॉम्पोनेंट हमेशा सुरक्षित रहते हैं।',
    auto_title: 'हमेशा सुरक्षित',
    auto_desc: 'सामने खुला ऐप, लॉन्चर, कीबोर्ड, एक्सेसिबिलिटी सेवाएँ, नोटिफ़िकेशन लिसनर और रूट मैनेजर को कभी नहीं छुआ जाता।',
    last_run: 'पिछली बार', stat_killed: 'साफ़ किए', stat_prot: 'सुरक्षित', stat_freed: 'खाली हुआ',
    avail_change: 'उपलब्ध RAM {0} → {1}', storage_change: 'खाली स्टोरेज {0} → {1}', show_log: 'लॉग देखें',
    cleaning_kill: 'ऐप्स बंद किए जा रहे हैं…', cleaning_force: 'ऐप्स Force Stop हो रहे हैं…', cleaning_cache: 'कैश साफ़ हो रहा है…',
    cleaning_wait: 'कृपया प्रतीक्षा करें, कुछ सेकंड लग सकते हैं।',
    done_toast: 'पूरा हुआ। {0} ऐप्स साफ़ किए गए।', done_cache_toast: '{0} ऐप्स का कैश साफ़ किया गया।', fail_toast: 'सफ़ाई विफल रही। लॉग जाँचें।',
    confirm_title: 'सभी ऐप्स Force Stop करें?',
    confirm_body: 'व्हाइटलिस्ट के बाहर के सभी ऐप्स Force Stop हो जाएँगे। उनके अलार्म और शेड्यूल्ड कार्य रद्द हो जाएँगे और ऐप दोबारा खोलने तक नोटिफ़िकेशन रुक सकते हैं। पहले अपने ज़रूरी ऐप्स को व्हाइटलिस्ट में जोड़ लें।',
    confirm_skip: 'दोबारा न पूछें', cancel: 'रद्द करें', confirm_go: 'Force Stop',
    search_ph: 'ऐप्स खोजें', f_user: 'यूज़र', f_system: 'सिस्टम', f_wl: 'सुरक्षित', f_all: 'सभी',
    loading_apps: 'ऐप्स लोड हो रहे हैं…', no_apps: 'कोई ऐप नहीं मिला',
    wl_hint: 'जिन ऐप्स का स्विच चालू है, क्लीनर उन्हें छोड़ देगा।', wl_count: '{0} सुरक्षित',
    sec_gfx: 'ग्राफ़िक्स',
    dev_gpu: 'GPU',
    dev_render: 'रेंडर इंजन',
    rnd_title: 'रेंडर इंजन',
    rnd_desc: 'चुनें कि सिस्टम इंटरफ़ेस कैसे ड्रॉ करे। बदलाव रीबूट के बाद पूरी तरह लागू होते हैं।',
    rnd_btn: 'रेंडर इंजन बदलें',
    rnd_default: 'डिफ़ॉल्ट',
    rnd_custom: 'कस्टम',
    rnd_apply_title: '{0} लागू करें?',
    rnd_apply_body: 'सेटिंग सेव होगी और रीबूट के बाद पूरी तरह लागू होगी। अगर डिवाइस इसके साथ बूट पूरा नहीं कर पाता, तो अगले बूट पर मॉड्यूल अपने-आप डिफ़ॉल्ट पर लौट आएगा।',
    rnd_angle_note: 'ANGLE तभी काम करता है जब आपके ROM में ANGLE ड्राइवर शामिल हो।',
    apply: 'लागू करें',
    rnd_saved: 'सेव हो गया। पूरी तरह लागू करने के लिए रीबूट करें।',
    rnd_reboot_title: 'अभी रीबूट करें?',
    rnd_reboot_body: 'नया रेंडर इंजन रीबूट के बाद पूरी तरह सक्रिय होगा।',
    later: 'बाद में',
    reboot: 'रीबूट',
    rnd_fail: 'रेंडर इंजन लागू नहीं हो सका।',
    save_fail: 'सेव नहीं हो सका। क्या मॉड्यूल इंस्टॉल है?'
  },
  es: {
    byline: 'por MaveYusril', refresh: 'Actualizar', language: 'Idioma', lang_title: 'Idioma',
    nav_clean: 'Limpieza', nav_wl: 'Lista blanca',
    ram_usage: 'Uso de RAM', mem_used: '{0} usados de {1}', mem_avail: 'Disponible: {0}', mem_swap: 'Swap usado: {0}',
    dev_title: 'Información del dispositivo', dev_name: 'Nombre del dispositivo', dev_chipset: 'Chipset', dev_ram: 'RAM',
    dev_storage: 'Capacidad de almacenamiento ROM', dev_android: 'Versión de Android', unknown: 'Desconocido', storage_free: '{0} libres',
    sec_clean: 'Limpiar',
    kill_title: 'Cerrar apps (Kill)', kill_desc: 'Las apps se detienen temporalmente, pero pueden volver a ejecutarse más tarde.\n(Añade apps a la lista blanca para que no se detengan).', kill_btn: 'Cerrar apps',
    force_title: 'Kill y forzar detención',
    force_desc: 'Las apps permanecen detenidas hasta que el dispositivo se reinicie o abras la app manualmente.\n(las notificaciones de las apps detenidas se retrasarán; usa la lista blanca para que las apps no se detengan y sus notificaciones no se retrasen).',
    force_btn: 'Kill y forzar detención',
    cache_title: 'Borrar caché de apps',
    cache_desc: 'Elimina la caché de todas las apps, incluidas las de la lista blanca, y libera almacenamiento. No borra cuentas ni datos de las apps.',
    cache_btn: 'Borrar caché',
    sec_options: 'Opciones',
    opt_drop: 'Drop caches', opt_drop_d: 'Limpiar también la caché de páginas tras limpiar la RAM',
    opt_sys: 'Incluir apps del sistema actualizadas', opt_sys_d: 'Como Chrome o YouTube. Los componentes centrales del sistema siempre quedan protegidos.',
    auto_title: 'Siempre protegidas',
    auto_desc: 'La app en primer plano, el launcher, el teclado, los servicios de accesibilidad, los oyentes de notificaciones y el gestor root nunca se tocan.',
    last_run: 'Última ejecución', stat_killed: 'Limpiadas', stat_prot: 'Protegidas', stat_freed: 'Liberado',
    avail_change: 'RAM disponible {0} → {1}', storage_change: 'Almacenamiento libre {0} → {1}', show_log: 'Ver registro',
    cleaning_kill: 'Cerrando apps…', cleaning_force: 'Forzando detención de apps…', cleaning_cache: 'Borrando caché…',
    cleaning_wait: 'Espera, puede tardar unos segundos.',
    done_toast: 'Listo. {0} apps limpiadas.', done_cache_toast: 'Caché borrada en {0} apps.', fail_toast: 'La limpieza falló. Revisa el registro.',
    confirm_title: '¿Forzar la detención de todas las apps?',
    confirm_body: 'Se forzará la detención de todas las apps fuera de tu lista blanca. Sus alarmas y tareas programadas se cancelan y las notificaciones pueden pausarse hasta que las abras de nuevo. Añade primero a la lista blanca las apps que necesites.',
    confirm_skip: 'No volver a preguntar', cancel: 'Cancelar', confirm_go: 'Forzar detención',
    search_ph: 'Buscar apps', f_user: 'Usuario', f_system: 'Sistema', f_wl: 'Protegidas', f_all: 'Todas',
    loading_apps: 'Cargando apps…', no_apps: 'No se encontraron apps',
    wl_hint: 'Las apps con el interruptor activado se omiten en la limpieza.', wl_count: '{0} protegidas',
    sec_gfx: 'Gráficos',
    dev_gpu: 'GPU',
    dev_render: 'Motor de renderizado',
    rnd_title: 'Motor de renderizado',
    rnd_desc: 'Elige cómo dibuja el sistema la interfaz. Los cambios se aplican por completo tras reiniciar.',
    rnd_btn: 'Cambiar motor de renderizado',
    rnd_default: 'Predeterminado',
    rnd_custom: 'Personalizado',
    rnd_apply_title: '¿Aplicar {0}?',
    rnd_apply_body: 'El ajuste se guarda y se aplica por completo tras reiniciar. Si el dispositivo no logra terminar de arrancar con él, el módulo vuelve a Predeterminado en el siguiente arranque.',
    rnd_angle_note: 'ANGLE solo funciona si tu ROM incluye el controlador ANGLE.',
    apply: 'Aplicar',
    rnd_saved: 'Guardado. Reinicia para aplicarlo por completo.',
    rnd_reboot_title: '¿Reiniciar ahora?',
    rnd_reboot_body: 'El nuevo motor de renderizado estará totalmente activo tras reiniciar.',
    later: 'Más tarde',
    reboot: 'Reiniciar',
    rnd_fail: 'No se pudo aplicar el motor de renderizado.',
    save_fail: 'No se pudo guardar. ¿Está instalado el módulo?'
  }
};

let lang = 'en'; // English (US) is the default language
try { const s = localStorage.getItem('lang'); if (s && I18N[s]) lang = s; } catch (e) { /* ignore */ }

const t = (k, ...a) => {
  let s = (I18N[lang] && I18N[lang][k]) ?? I18N.en[k] ?? k;
  a.forEach((v, i) => { s = s.replace('{' + i + '}', v); });
  return s;
};
function applyI18n() {
  document.documentElement.lang = lang;
  $$('[data-i18n]').forEach(el => { el.textContent = t(el.dataset.i18n); });
  $$('[data-i18n-ph]').forEach(el => { el.placeholder = t(el.dataset.i18nPh); });
  $$('[data-i18n-aria]').forEach(el => el.setAttribute('aria-label', t(el.dataset.i18nAria)));
}

/* ---------------- shell bridge ---------------- */
function exec(cmd) {
  return new Promise(resolve => {
    if (!hasKsu) { resolve(mockExec(cmd)); return; }
    const cb = 'cb_' + Date.now() + '_' + Math.random().toString(36).slice(2);
    window[cb] = (errno, stdout, stderr) => {
      delete window[cb];
      resolve({ errno, stdout: stdout || '', stderr: stderr || '' });
    };
    try { ksu.exec(cmd, '{}', cb); }
    catch (e) { delete window[cb]; resolve({ errno: -1, stdout: '', stderr: String(e) }); }
  });
}

/* demo mode (plain browser) */
function mockExec(cmd) {
  const out = (s = '') => ({ errno: 0, stdout: s, stderr: '' });
  if (cmd.includes('##MEM')) {
    return out('##MEM\nMemTotal: 7864320 kB\nMemAvailable: 3145728 kB\nSwapTotal: 2097152 kB\nSwapFree: 1572864 kB\n##CFG\nDROP_CACHES=1\n##WL\ncom.whatsapp\n' +
      '##DEV\nro.product.marketname=Demo Phone 12\nro.soc.manufacturer=Qualcomm\nro.soc.model=SM8550\nro.build.version.release=14\nro.build.version.sdk=34\n' +
      'df=/dev/block/dm-9 233000000 120000000 113000000 52% /data\ngles=GLES: Qualcomm, Adreno (TM) 740, OpenGL ES 3.2\n' +
      '##RND\nid=default\nhwui=-\nbackend=-\nangle=0\npipeline=Skia (OpenGL)\n');
  }
  if (cmd.startsWith('cat /proc/meminfo')) {
    return out('MemTotal: 7864320 kB\nMemAvailable: 3600000 kB\nSwapTotal: 2097152 kB\nSwapFree: 1700000 kB\n');
  }
  if (cmd.includes('render.sh')) {
    return out(cmd.includes(' set ') ? 'OK\n' : 'id=default\nhwui=-\nbackend=-\nangle=0\npipeline=Skia (OpenGL)\n');
  }
  if (cmd.includes('ramclean.sh')) {
    const cache = cmd.includes(' cache');
    return new Promise(r => setTimeout(() => r(out('Mode: demo\n  - com.instagram.android\n  - org.telegram.messenger\nCleaned 2 apps\n' +
      '@@RESULT cache=' + (cache ? 1 : 0) + ' killed=2 protected=1 total_kb=7864320 before_kb=3145728 after_kb=3600000\n')), 1500));
  }
  if (cmd.includes('pm list packages')) {
    return out('package:com.whatsapp\npackage:com.instagram.android\npackage:org.telegram.messenger\n##SYS\npackage:com.android.chrome\npackage:com.google.android.youtube\n');
  }
  return out();
}

/* ---------------- state ---------------- */
const state = {
  wl: new Set(), apps: [], appsLoaded: false, loadingApps: false,
  filter: 'user', page: 'clean', busy: false, mem: null, dev: null,
  cfg: { DROP_CACHES: '0', INCLUDE_SYSTEM: '0' }
};

const esc = s => String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const fmtKb = kb => kb >= 1048576 ? (kb / 1048576).toFixed(1) + ' GB' : Math.round(kb / 1024) + ' MB';
const debounce = (fn, ms) => { let id; return (...a) => { clearTimeout(id); id = setTimeout(() => fn(...a), ms); }; };

let snackTimer;
function toast(msg) {
  const el = $('#snackbar');
  el.textContent = msg;
  el.classList.add('show');
  clearTimeout(snackTimer);
  snackTimer = setTimeout(() => el.classList.remove('show'), 3200);
}

/* ---------------- memory ---------------- */
function parseMem(text) {
  const mi = {};
  text.split('\n').forEach(l => { const m = l.match(/^(\w+):\s+(\d+)/); if (m) mi[m[1]] = +m[2]; });
  return mi;
}
function renderMem(mi) {
  const total = mi.MemTotal || 0, avail = mi.MemAvailable || 0;
  if (!total) return;
  state.mem = mi;
  const used = total - avail;
  const pct = Math.round(used / total * 100);
  $('#mem-pct').textContent = pct;
  $('#mem-used').textContent = t('mem_used', fmtKb(used), fmtKb(total));
  $('#mem-avail').textContent = t('mem_avail', fmtKb(avail));
  $('#mem-swap').textContent = mi.SwapTotal ? t('mem_swap', fmtKb(mi.SwapTotal - (mi.SwapFree || 0))) : '';
  const bar = $('#gauge-bar');
  bar.style.strokeDashoffset = 326.73 * (1 - pct / 100);
  bar.classList.toggle('is-high', pct >= 90);
}
async function refreshMem() {
  const r = await exec('cat /proc/meminfo');
  renderMem(parseMem(r.stdout));
}

/* @@SOC-START */
// Processor marketing names. Unknown codes fall back to "<vendor> <code>".
const MTK = {
  MT6781: 'Helio G96', MT6785: 'Helio G90T', MT6785T: 'Helio G95', MT6789: 'Helio G99',
  MT6833: 'Dimensity 700', MT6853: 'Dimensity 720', MT6853T: 'Dimensity 800U', MT6855: 'Dimensity 930',
  MT6873: 'Dimensity 800', MT6875: 'Dimensity 820', MT6877V: 'Dimensity 900', MT6883: 'Dimensity 1000C',
  MT6885: 'Dimensity 1000L', MT6889: 'Dimensity 1000', MT6891: 'Dimensity 1100', MT6893: 'Dimensity 1200',
  MT6895: 'Dimensity 8100', MT6896: 'Dimensity 8200', MT6886: 'Dimensity 7200', MT6878: 'Dimensity 7300',
  MT6897: 'Dimensity 8300', MT6899: 'Dimensity 8400 Ultra',
  MT6983: 'Dimensity 9000', MT6985: 'Dimensity 9200', MT6989: 'Dimensity 9300', MT6991: 'Dimensity 9400'
};
const QCOM = {
  SM8150: 'Snapdragon 855', 'SM8150-AC': 'Snapdragon 855+', SM8250: 'Snapdragon 865', 'SM8250-AB': 'Snapdragon 865+',
  'SM8250-AC': 'Snapdragon 870', SM8350: 'Snapdragon 888', 'SM8350-AC': 'Snapdragon 888+',
  SM8450: 'Snapdragon 8 Gen 1', SM8475: 'Snapdragon 8+ Gen 1', SM8550: 'Snapdragon 8 Gen 2',
  SM8650: 'Snapdragon 8 Gen 3', SM8635: 'Snapdragon 8s Gen 3', SM8735: 'Snapdragon 8s Gen 4', SM8750: 'Snapdragon 8 Elite',
  SM7150: 'Snapdragon 730', SM7125: 'Snapdragon 720G', SM7250: 'Snapdragon 765G', SM7325: 'Snapdragon 778G',
  SM7350: 'Snapdragon 780G', SM7450: 'Snapdragon 7 Gen 1', SM7475: 'Snapdragon 7+ Gen 2', SM7435: 'Snapdragon 7s Gen 2',
  SM7550: 'Snapdragon 7 Gen 3', SM7635: 'Snapdragon 7s Gen 3', SM7675: 'Snapdragon 7+ Gen 3',
  SM6375: 'Snapdragon 695', SM6225: 'Snapdragon 680', SM6115: 'Snapdragon 662', SM6125: 'Snapdragon 665',
  SM6350: 'Snapdragon 690', SM6450: 'Snapdragon 6 Gen 1', SM6475: 'Snapdragon 6 Gen 3',
  SM4350: 'Snapdragon 480', SM4375: 'Snapdragon 4 Gen 1', SM4450: 'Snapdragon 4 Gen 2', SM4635: 'Snapdragon 4s Gen 2'
};
const QCODE = {
  msmnile: 'Snapdragon 855', kona: 'Snapdragon 865', lahaina: 'Snapdragon 888', taro: 'Snapdragon 8 Gen 1',
  cape: 'Snapdragon 8+ Gen 1', kalama: 'Snapdragon 8 Gen 2', pineapple: 'Snapdragon 8 Gen 3', sun: 'Snapdragon 8 Elite',
  lito: 'Snapdragon 765G', yupik: 'Snapdragon 778G', bengal: 'Snapdragon 662', holi: 'Snapdragon 480'
};
const EXY = {
  S5E9945: 'Exynos 2400', S5E9955: 'Exynos 2500', S5E9925: 'Exynos 2200', S5E9840: 'Exynos 2100', S5E9830: 'Exynos 990',
  S5E8845: 'Exynos 1480', S5E8835: 'Exynos 1380', S5E8825: 'Exynos 1280'
};
const TENSOR = { GS101: 'Tensor G1', GS201: 'Tensor G2', GS301: 'Tensor G3', ZUMA: 'Tensor G3', ZUMAPRO: 'Tensor G4' };

function resolveChip(p) {
  const man = (p['ro.soc.manufacturer'] || '').trim();
  const cands = [p['ro.soc.model'], p['ro.vendor.soc.model.external_name'], p.hw, p['ro.board.platform'],
    p['ro.hardware.chipname'], p['ro.hardware']].filter(Boolean).map(x => x.trim()).filter(Boolean);
  // some ROMs already expose a friendly name (e.g. "Tensor G3")
  const friendly = cands.find(c => /Snapdragon|Dimensity|Helio|Tensor|Exynos|Kirin/i.test(c));
  if (friendly) return man && !friendly.toLowerCase().includes(man.toLowerCase()) ? man + ' ' + friendly : friendly;
  for (const raw of cands) {
    const c = raw.toUpperCase();
    let m, n;
    if ((m = c.match(/MT\d{4}[A-Z]?/)) && (n = MTK[m[0]] || MTK[m[0].slice(0, 6)])) return 'MediaTek ' + n;
    if ((m = c.match(/SM\d{4}(?:-[A-Z]{2})?/)) && (n = QCOM[m[0]] || QCOM[m[0].slice(0, 6)])) return 'Qualcomm ' + n;
    if ((m = c.match(/S5E\d{4}/)) && (n = EXY[m[0]])) return 'Samsung ' + n;
    if ((m = c.match(/GS\d{3}|ZUMAPRO|ZUMA/)) && (n = TENSOR[m[0]])) return 'Google ' + n;
    if (QCODE[raw.toLowerCase()]) return 'Qualcomm ' + QCODE[raw.toLowerCase()];
    if ((m = c.match(/SDM(\d{3})/))) return 'Qualcomm Snapdragon ' + m[1];
  }
  const mod = p['ro.soc.model'] || p['ro.hardware.chipname'] || p['ro.board.platform'] || p['ro.hardware'] || '';
  return (man + ' ' + mod).trim();
}

function resolveGpu(p) {
  const re = /(Adreno(?: \(TM\))? ?\d+|Mali-[A-Za-z0-9-]+(?: MC\d+)?|Immortalis-[A-Za-z0-9]+(?: MC\d+)?|Xclipse[ -]?\d+\w*|PowerVR[\w -]*\w)/i;
  for (const src of [p.gles, p.kgsl, p.mali]) {
    const m = src && src.match(re);
    if (m) return m[1].replace(/\s*\(TM\)/i, '').replace(/^Adreno\s*(\d)/i, 'Adreno $1').trim();
  }
  const raw = p.vk || p.egl || '';
  return raw ? raw.charAt(0).toUpperCase() + raw.slice(1) : '';
}
/* @@SOC-END */

/* ---------------- device info ---------------- */
function parseDev(lines) {
  const p = {};
  lines.forEach(l => { const m = l.match(/^([^=\s]+)=(.*)$/); if (m) p[m[1]] = m[2].trim(); });
  return p;
}
function renderDevice() {
  const p = state.dev;
  if (!p) return;
  const unk = t('unknown');
  // name
  let name = p['ro.product.marketname'] || p['ro.vendor.oplus.market.name'] || p['ro.config.marketing_name'] || '';
  if (!name) {
    const man = (p['ro.product.manufacturer'] || '').trim();
    const model = p['ro.product.model'] || '';
    const manCap = man ? man.charAt(0).toUpperCase() + man.slice(1) : '';
    name = model.toLowerCase().startsWith(man.toLowerCase()) ? model : (manCap + ' ' + model).trim();
  }
  const chip = resolveChip(p);
  const gpu = resolveGpu(p);
  // ram (installed size ≈ MemTotal rounded up to a whole GB)
  const memKb = state.mem ? state.mem.MemTotal : 0;
  const ram = memKb ? Math.ceil(memKb / 1048576) + ' GB' : '';
  // rom storage (/data size rounded up to the nominal capacity)
  let storage = '';
  const df = (p.df || '').split(/\s+/);
  const totalKb = +df[1], freeKb = +df[3];
  if (totalKb > 0) {
    const gb = totalKb / 1048576;
    const nominal = [8, 16, 32, 64, 128, 256, 512, 1024, 2048].find(n => n >= gb) || Math.ceil(gb);
    storage = (nominal >= 1024 ? (nominal / 1024) + ' TB' : nominal + ' GB');
    if (freeKb > 0) storage += ' · ' + t('storage_free', fmtKb(freeKb));
  }
  const android = p['ro.build.version.release']
    ? 'Android ' + p['ro.build.version.release'] + (p['ro.build.version.sdk'] ? ' (API ' + p['ro.build.version.sdk'] + ')' : '')
    : '';
  $('#dev-name').textContent = name || unk;
  $('#dev-chipset').textContent = chip || unk;
  $('#dev-gpu').textContent = gpu || unk;
  $('#dev-ram').textContent = ram || unk;
  $('#dev-storage').textContent = storage || unk;
  $('#dev-android').textContent = android || unk;
  renderRender();
}

/* ---------------- config + whitelist storage ---------------- */
const DEV_CMD = 'for k in ro.product.marketname ro.vendor.oplus.market.name ro.config.marketing_name ro.product.manufacturer ro.product.model ' +
  'ro.soc.manufacturer ro.soc.model ro.hardware.chipname ro.board.platform ro.hardware ro.build.version.release ro.build.version.sdk; ' +
  'do echo "$k=$(getprop $k)"; done; echo "df=$(df -k /data | tail -n 1)"; ' +
  'echo "hw=$(grep -m1 Hardware /proc/cpuinfo | cut -d: -f2)"; ' +
  'echo "gles=$(dumpsys SurfaceFlinger 2>/dev/null | grep -m1 \'GLES:\')"; ' +
  'echo "kgsl=$(cat /sys/class/kgsl/kgsl-3d0/gpu_model 2>/dev/null)"; ' +
  'echo "mali=$(head -n 1 /sys/class/misc/mali0/device/gpuinfo 2>/dev/null)"; ' +
  'echo "egl=$(getprop ro.hardware.egl)"; echo "vk=$(getprop ro.hardware.vulkan)"';

async function loadState() {
  const r = await exec(
    `mkdir -p ${DATA}; ` +
    `[ -f ${WL_FILE} ] || { [ -f ${MOD}/default_whitelist.txt ] && cp ${MOD}/default_whitelist.txt ${WL_FILE} || : > ${WL_FILE}; }; ` +
    `[ -f ${CFG_FILE} ] || : > ${CFG_FILE}; ` +
    `echo '##MEM'; cat /proc/meminfo; echo '##CFG'; cat ${CFG_FILE}; echo '##WL'; cat ${WL_FILE}; echo '##DEV'; ${DEV_CMD}; echo '##RND'; sh ${MOD}/render.sh get`
  );
  const sec = { MEM: [], CFG: [], WL: [], DEV: [], RND: [] };
  let cur = null;
  r.stdout.split('\n').forEach(line => {
    const m = line.match(/^##(MEM|CFG|WL|DEV|RND)$/);
    if (m) { cur = m[1]; return; }
    if (cur) sec[cur].push(line);
  });
  renderMem(parseMem(sec.MEM.join('\n')));
  sec.CFG.forEach(l => { const m = l.trim().match(/^(\w+)=([\w-]+)$/); if (m) state.cfg[m[1]] = m[2]; });
  $('#opt-drop').checked = state.cfg.DROP_CACHES === '1';
  $('#opt-sys').checked = state.cfg.INCLUDE_SYSTEM === '1';
  if (state.cfg.LANG && I18N[state.cfg.LANG] && state.cfg.LANG !== lang) {
    lang = state.cfg.LANG;
    try { localStorage.setItem('lang', lang); } catch (e) { /* ignore */ }
    applyI18n();
    renderMem(state.mem || {});
  }
  state.wl = new Set(sec.WL.map(l => l.replace(/#.*/, '').trim()).filter(p => PKG_RE.test(p)));
  state.dev = parseDev(sec.DEV);
  state.rnd = parseDev(sec.RND);
  renderDevice();
  updateWlCounts();
}

async function saveCfg() {
  state.cfg.DROP_CACHES = $('#opt-drop').checked ? '1' : '0';
  state.cfg.INCLUDE_SYSTEM = $('#opt-sys').checked ? '1' : '0';
  state.cfg.LANG = lang;
  const r = await exec(`printf '%s\\n' DROP_CACHES=${state.cfg.DROP_CACHES} INCLUDE_SYSTEM=${state.cfg.INCLUDE_SYSTEM} LANG=${lang} RENDER=${state.cfg.RENDER || 'default'} > ${CFG_FILE}`);
  if (r.errno) toast(t('save_fail'));
}

let saveTimer;
function saveWl() {
  clearTimeout(saveTimer);
  saveTimer = setTimeout(async () => {
    const args = [...state.wl].sort().map(p => `'${p}'`).join(' ');
    const r = await exec(`printf '%s\\n' '# Simple Ram and Cache Cleaner whitelist (one package per line)' ${args} > ${WL_FILE}`);
    if (r.errno) toast(t('save_fail'));
  }, 250);
}

/* ---------------- language ---------------- */
function openLang() {
  $('#lang-list').innerHTML = LANGS.map(x =>
    `<label class="lang-item"><input type="radio" name="lang" value="${x.code}"${x.code === lang ? ' checked' : ''}><span>${x.name}</span></label>`
  ).join('');
  $('#langdlg').hidden = false;
}
function setLang(code) {
  if (!I18N[code]) return;
  lang = code;
  try { localStorage.setItem('lang', code); } catch (e) { /* ignore */ }
  $('#langdlg').hidden = true;
  applyI18n();
  if (state.mem) renderMem(state.mem);
  renderDevice();
  updateWlCounts();
  if (state.appsLoaded) renderList();
  saveCfg();
}

/* ---------------- apps list ---------------- */
async function loadApps() {
  state.loadingApps = true;
  showAppsState(t('loading_apps'), true);
  $('#applist').innerHTML = '';
  let apps = [];
  try {
    if (hasKsu && typeof ksu.listPackages === 'function' && typeof ksu.getPackagesInfo === 'function') {
      await new Promise(r => setTimeout(r, 30));
      const user = JSON.parse(ksu.listPackages('user') || '[]');
      const sys = JSON.parse(ksu.listPackages('system') || '[]');
      const all = user.concat(sys);
      if (all.length) {
        const sysSet = new Set(sys);
        const info = JSON.parse(ksu.getPackagesInfo(JSON.stringify(all)) || '[]');
        const names = new Map(info.map(i => [i.packageName, i.appLabel]));
        apps = all.map(p => ({ pkg: p, label: names.get(p) || p, system: sysSet.has(p) }));
      }
    }
  } catch (e) { apps = []; }

  if (!apps.length) { // fallback: plain shell, no labels
    const r = await exec("pm list packages -3 | sed 's/^package://'; echo '##SYS'; pm list packages -s | sed 's/^package://'");
    let sysPart = false;
    r.stdout.split('\n').forEach(l => {
      l = l.trim();
      if (l === '##SYS') { sysPart = true; return; }
      if (l) apps.push({ pkg: l, label: l, system: sysPart });
    });
  }

  const map = new Map();
  apps.forEach(a => { if (PKG_RE.test(a.pkg) && !map.has(a.pkg)) map.set(a.pkg, a); });
  state.apps = [...map.values()];
  state.appsLoaded = true;
  state.loadingApps = false;
  updateWlCounts();
  renderList();
}

function showAppsState(text, spinner) {
  const el = $('#apps-state');
  if (!text) { el.hidden = true; el.innerHTML = ''; return; }
  el.hidden = false;
  el.innerHTML = (spinner ? '<svg class="spinner" viewBox="0 0 48 48"><circle cx="24" cy="24" r="18" fill="none" stroke-width="5" stroke-linecap="round"/></svg>' : '') +
    '<p>' + esc(text) + '</p>';
}

function renderList() {
  const q = $('#q').value.trim().toLowerCase();
  const f = state.filter;
  const items = state.apps.filter(a => {
    if (f === 'user' && a.system) return false;
    if (f === 'system' && !a.system) return false;
    if (f === 'wl' && !state.wl.has(a.pkg)) return false;
    return !q || a.label.toLowerCase().includes(q) || a.pkg.toLowerCase().includes(q);
  });
  items.sort((a, b) => (state.wl.has(b.pkg) - state.wl.has(a.pkg)) || a.label.localeCompare(b.label));

  showAppsState(items.length ? '' : t('no_apps'), false);
  $('#applist').innerHTML = items.map(a => {
    const on = state.wl.has(a.pkg);
    const ch = (a.label.match(/[A-Za-z0-9]/) || ['?'])[0].toUpperCase();
    return `<li class="${on ? 'on' : ''}"><label class="app-row" data-pkg="${a.pkg}">` +
      `<span class="app-icon"><span>${ch}</span><img src="ksu://icon/${a.pkg}" loading="lazy" alt=""></span>` +
      `<span class="app-text"><b>${esc(a.label)}</b><small>${a.pkg}</small></span>` +
      `<input type="checkbox" class="switch"${on ? ' checked' : ''}></label></li>`;
  }).join('');
}

function updateWlCounts() {
  const n = state.appsLoaded ? state.apps.filter(a => state.wl.has(a.pkg)).length : state.wl.size;
  const b = $('#wl-badge');
  b.hidden = n === 0;
  b.textContent = n;
  $('#wl-summary').textContent = t('wl_count', n);
}

/* ---------------- cleaning ---------------- */
function askDialog({ title, body, ok, cancel, skip }) {
  return new Promise(res => {
    const d = $('#dialog');
    $('#dlg-title').textContent = title;
    $('#dlg-body').textContent = body;
    $('#dlg-ok').textContent = ok;
    $('#dlg-cancel').textContent = cancel || t('cancel');
    $('#dlg-skip-row').hidden = !skip;
    $('#dlg-skip').checked = false;
    d.hidden = false;
    const done = v => { d.hidden = true; d.onclick = null; res(v); };
    $('#dlg-ok').onclick = () => done(true);
    $('#dlg-cancel').onclick = () => done(false);
    d.onclick = e => { if (e.target === d) done(false); };
  });
}

async function confirmForce() {
  try { if (localStorage.getItem('skipConfirm') === '1') return true; } catch (e) { /* ignore */ }
  const ok = await askDialog({ title: t('confirm_title'), body: t('confirm_body'), ok: t('confirm_go'), skip: true });
  if (ok && $('#dlg-skip').checked) { try { localStorage.setItem('skipConfirm', '1'); } catch (e) { /* ignore */ } }
  return ok;
}

const BUSY_KEY = { kill: 'cleaning_kill', force: 'cleaning_force', cache: 'cleaning_cache' };

async function runClean(mode) {
  if (state.busy) return;
  if (mode === 'force' && !(await confirmForce())) return;
  state.busy = true;
  $('#busy-title').textContent = t(BUSY_KEY[mode]);
  $('#busy').hidden = false;

  const r = await exec(`sh ${MOD}/ramclean.sh ${mode} 2>&1`);

  $('#busy').hidden = true;
  state.busy = false;

  const lines = r.stdout.split('\n');
  const resLine = lines.find(l => l.startsWith('@@RESULT'));
  const log = lines.filter(l => !l.startsWith('@@')).join('\n') + (r.stderr ? '\n' + r.stderr : '');
  if (!resLine) {
    showResult({ cache: mode === 'cache' ? 1 : 0, killed: 0, protected: 0, before_kb: 0, after_kb: 0 }, log || 'No output (errno ' + r.errno + ')');
    toast(t('fail_toast'));
    return;
  }
  const res = {};
  resLine.replace(/(\w+)=(\d+)/g, (_, k, v) => { res[k] = +v; return ''; });
  showResult(res, log);
  toast(t(res.cache ? 'done_cache_toast' : 'done_toast', res.killed));
  refreshMem();
}

function showResult(r, log) {
  $('#result').hidden = false;
  $('#st-killed').textContent = r.killed;
  $('#st-prot').textContent = r.protected;
  $('#st-freed').textContent = fmtKb(Math.max(0, r.after_kb - r.before_kb));
  $('#res-avail').textContent = r.before_kb ? t(r.cache ? 'storage_change' : 'avail_change', fmtKb(r.before_kb), fmtKb(r.after_kb)) : '';
  $('#res-log').textContent = log.trim();
  $('#result').scrollIntoView({ behavior: 'smooth', block: 'nearest' });
}

/* ---------------- render engine ---------------- */
const RND_OPTS = [
  ['default', null], ['vulkan', 'Vulkan'], ['opengl', 'OpenGL'], ['skiavk', 'SkiaVK'], ['skiagl', 'SkiaGL'], ['angle', 'ANGLE']
];
const rndLabel = id => {
  const o = RND_OPTS.find(x => x[0] === id);
  return o ? (o[1] || t('rnd_default')) : t('rnd_custom');
};
function rndText() {
  const r = state.rnd;
  if (!r || !r.id) return '';
  let s = rndLabel(r.id);
  if (r.id === 'custom') s += ' (' + [r.hwui, r.backend].filter(x => x && x !== '-').join(' / ') + ')';
  if (r.pipeline) s += ' · ' + r.pipeline;
  return s;
}
function renderRender() {
  const txt = rndText() || t('unknown');
  $('#dev-render').textContent = txt;
  $('#rnd-now').textContent = txt;
}
async function refreshRnd() {
  const r = await exec(`sh ${MOD}/render.sh get`);
  state.rnd = parseDev(r.stdout.split('\n'));
  renderRender();
}
function openRnd() {
  const cur = state.rnd ? state.rnd.id : 'default';
  $('#rnd-list').innerHTML = RND_OPTS.map(o =>
    `<label class="lang-item"><input type="radio" name="rnd" value="${o[0]}"${o[0] === cur ? ' checked' : ''}><span>${esc(o[1] || t('rnd_default'))}</span></label>`
  ).join('');
  $('#rnddlg').hidden = false;
}
async function chooseRnd(id) {
  $('#rnddlg').hidden = true;
  if (!RND_OPTS.some(o => o[0] === id)) return;
  if (state.rnd && state.rnd.id === id) return;
  const ok = await askDialog({
    title: t('rnd_apply_title', rndLabel(id)),
    body: t('rnd_apply_body') + (id === 'angle' ? '\n\n' + t('rnd_angle_note') : ''),
    ok: t('apply')
  });
  if (!ok) return;
  const r = await exec(`sh ${MOD}/render.sh set ${id} 2>&1`);
  if (r.errno || !/^OK/m.test(r.stdout)) { toast(t('rnd_fail')); return; }
  state.cfg.RENDER = id;
  await refreshRnd();
  toast(t('rnd_saved'));
  const reboot = await askDialog({ title: t('rnd_reboot_title'), body: t('rnd_reboot_body'), ok: t('reboot'), cancel: t('later') });
  if (reboot) exec('reboot');
}

/* ---------------- navigation + events ---------------- */
function go(page) {
  state.page = page;
  $$('.page').forEach(p => p.classList.toggle('is-active', p.id === 'page-' + page));
  $$('.nav-item').forEach(n => n.classList.toggle('is-active', n.dataset.page === page));
  window.scrollTo(0, 0);
  if (page === 'wl' && !state.appsLoaded && !state.loadingApps) loadApps();
}

function bind() {
  $$('.nav-item').forEach(n => n.addEventListener('click', () => go(n.dataset.page)));
  $('#btn-refresh').addEventListener('click', () => {
    if (state.page === 'wl') loadApps(); else refreshMem();
  });
  $('#btn-lang').addEventListener('click', openLang);
  $('#lang-cancel').addEventListener('click', () => { $('#langdlg').hidden = true; });
  $('#langdlg').addEventListener('click', e => { if (e.target.id === 'langdlg') $('#langdlg').hidden = true; });
  $('#lang-list').addEventListener('change', e => { if (e.target.name === 'lang') setLang(e.target.value); });

  $('#btn-kill').addEventListener('click', () => runClean('kill'));
  $('#btn-force').addEventListener('click', () => runClean('force'));
  $('#btn-cache').addEventListener('click', () => runClean('cache'));
  $('#btn-rnd').addEventListener('click', openRnd);
  $('#rnd-cancel').addEventListener('click', () => { $('#rnddlg').hidden = true; });
  $('#rnddlg').addEventListener('click', e => { if (e.target.id === 'rnddlg') $('#rnddlg').hidden = true; });
  $('#rnd-list').addEventListener('change', e => { if (e.target.name === 'rnd') chooseRnd(e.target.value); });
  $('#opt-drop').addEventListener('change', saveCfg);
  $('#opt-sys').addEventListener('change', saveCfg);

  const q = $('#q');
  q.addEventListener('input', debounce(() => { $('#q-clear').hidden = !q.value; renderList(); }, 120));
  $('#q-clear').addEventListener('click', () => { q.value = ''; $('#q-clear').hidden = true; renderList(); q.focus(); });

  $('#chips').addEventListener('click', e => {
    const c = e.target.closest('.chip');
    if (!c) return;
    state.filter = c.dataset.f;
    $$('.chip').forEach(x => x.classList.toggle('is-selected', x === c));
    renderList();
  });

  const list = $('#applist');
  list.addEventListener('change', e => {
    const cb = e.target.closest('.switch');
    if (!cb) return;
    const row = cb.closest('.app-row');
    const pkg = row.dataset.pkg;
    if (cb.checked) state.wl.add(pkg); else state.wl.delete(pkg);
    row.parentElement.classList.toggle('on', cb.checked);
    updateWlCounts();
    saveWl();
  });
  list.addEventListener('error', e => { if (e.target.tagName === 'IMG') e.target.remove(); }, true);

  window.addEventListener('scroll', () => $('#topbar').classList.toggle('scrolled', window.scrollY > 4), { passive: true });

  document.addEventListener('pointerdown', e => {
    const host = e.target.closest('.btn,.chip,.icon-btn,.app-row,.row,.lang-item');
    if (!host || host.disabled) return;
    const rc = host.getBoundingClientRect();
    const size = Math.max(rc.width, rc.height) * 2;
    const s = document.createElement('span');
    s.className = 'ripple';
    s.style.cssText = `width:${size}px;height:${size}px;left:${e.clientX - rc.left - size / 2}px;top:${e.clientY - rc.top - size / 2}px`;
    host.appendChild(s);
    s.addEventListener('animationend', () => s.remove());
  });
}

applyI18n();
bind();
loadState();
})();
