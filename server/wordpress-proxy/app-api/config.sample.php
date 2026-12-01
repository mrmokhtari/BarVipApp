<?php
// این فایل را با نام config.inc.php کپی کنید و مقدارها را بگذارید.
// config.inc.php را هیچ‌وقت در گیت یا جای عمومی نگذارید.
if (!defined('BARVIP_PROXY')) { http_response_code(404); exit; }

return [
    // مقصد واقعی (بدون / آخر). پروکسی v1/... را به انتهای آن اضافه می‌کند.
    'upstream'  => 'https://api.ebjame.ir/app',

    // مقدار ProxyKey که صاحب پروژه از تنظیمات سرور می‌دهد. خودتان رمز نسازید؛
    // سرور فقط درخواست‌هایی را می‌پذیرد که دقیقاً همین مقدار را در هدر X-Proxy-Key دارند.
    'proxy_key' => 'PASTE_THE_PROXYKEY_FROM_THE_SERVER_HERE',

    // سایت پشت Cloudflare نیست: false بماند. فقط اگر سایت پشت Cloudflare رفت true شود؛
    // در غیر این صورت هدر CF-Connecting-IP قابل جعل است و سقف درخواست‌ها را دور می‌زند.
    'trust_cloudflare' => false,
];
