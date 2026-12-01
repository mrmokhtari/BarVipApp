<?php
// این فایل را با نام config.inc.php کپی کنید و مقدارها را عوض کنید.
// config.inc.php را هیچ‌وقت در گیت یا جای عمومی نگذارید.
if (!defined('BARVIP_PROXY')) { http_response_code(404); exit; }

return [
    // مقصد واقعی (بدون / آخر). اپ v1/... را به انتهای آن اضافه می‌کند.
    'upstream'  => 'https://api.ebjame.ir/app',

    // رمز مشترک با CargoApi: سرور فقط درخواست‌هایی را می‌پذیرد که این هدر را دارند.
    // یک رشتهٔ تصادفی بلند بسازید (مثلاً با: php -r "echo bin2hex(random_bytes(32));")
    'proxy_key' => 'CHANGE_ME_TO_A_LONG_RANDOM_SECRET',
];
