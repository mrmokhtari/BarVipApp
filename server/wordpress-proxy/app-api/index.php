<?php
/**
 * پروکسی API اپلیکیشن «اعلام بار ویژه»
 *
 * اپ همهٔ درخواست‌ها را به  https://ebjame.ir/app-api/v1/...  می‌فرستد و این فایل آن را
 * به  https://api.ebjame.ir/app/v1/...  می‌رساند و پاسخ را عیناً برمی‌گرداند.
 * به وردپرس وابسته نیست و وردپرس هم بارگذاری نمی‌شود (سریع‌تر و سبک‌تر).
 *
 * نصب: پوشهٔ app-api را کنار پوشهٔ wp-content در ریشهٔ سایت (public_html) بگذارید،
 * config.inc.php را از روی config.sample.php بسازید و رمز را در آن بنویسید.
 */

define('BARVIP_PROXY', true);

$config = require __DIR__ . '/config.inc.php';

$UPSTREAM      = rtrim($config['upstream'], '/');   // https://api.ebjame.ir/app
$PROXY_KEY     = $config['proxy_key'];
$MAX_BODY      = 64 * 1024;                         // بزرگ‌ترین بدنهٔ درخواست: ۶۴ کیلوبایت
$ALLOWED_METHODS = ['GET', 'POST', 'PUT', 'DELETE'];

header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');
header('X-Content-Type-Options: nosniff');

function fail(int $status, string $code, string $message): void {
    http_response_code($status);
    echo json_encode(['error' => $code, 'message' => $message], JSON_UNESCAPED_UNICODE);
    exit;
}

// ---- مسیر: هر چیزی بعد از /app-api/ (مثلاً v1/cargos) ----
$uri  = $_SERVER['REQUEST_URI'] ?? '/';
$path = parse_url($uri, PHP_URL_PATH) ?: '/';
$base = rtrim(dirname($_SERVER['SCRIPT_NAME']), '/');          // معمولاً /app-api
if ($base !== '' && strpos($path, $base . '/') === 0) {
    $path = substr($path, strlen($base) + 1);
}
$path = ltrim($path, '/');

// فقط مسیرهای نسخهٔ ۱ با کاراکترهای امن؛ جلوی ../ و مسیرهای دیگر سرور را می‌گیرد
if (!preg_match('#^v1/[a-z0-9_\-/]{1,100}$#', $path) || strpos($path, '..') !== false) {
    fail(404, 'not_found', 'مسیر پیدا نشد.');
}

$method = strtoupper($_SERVER['REQUEST_METHOD'] ?? 'GET');
if (!in_array($method, $ALLOWED_METHODS, true)) {
    fail(405, 'method_not_allowed', 'این نوع درخواست پشتیبانی نمی‌شود.');
}

// ---- بدنه ----
$body = '';
if ($method !== 'GET') {
    $len = (int)($_SERVER['CONTENT_LENGTH'] ?? 0);
    if ($len > $MAX_BODY) fail(413, 'too_large', 'درخواست بیش از حد بزرگ است.');
    $body = (string)file_get_contents('php://input', false, null, 0, $MAX_BODY + 1);
    if (strlen($body) > $MAX_BODY) fail(413, 'too_large', 'درخواست بیش از حد بزرگ است.');
}

// ---- هدرها ----
// بسیاری از هاست‌ها هدر Authorization را حذف می‌کنند؛ .htaccess آن را در متغیر محیطی می‌گذارد
$auth = $_SERVER['HTTP_AUTHORIZATION'] ?? $_SERVER['REDIRECT_HTTP_AUTHORIZATION'] ?? '';
if ($auth === '' && function_exists('getallheaders')) {
    foreach (getallheaders() as $k => $v) {
        if (strcasecmp($k, 'Authorization') === 0) { $auth = $v; break; }
    }
}

// IP واقعی راننده: فقط REMOTE_ADDR. سایت پشت Cloudflare نیست و هدر CF-Connecting-IP قابل جعل است؛
// فقط اگر trust_cloudflare در config.inc.php روشن باشد آن هدر پذیرفته می‌شود.
$clientIp = $_SERVER['REMOTE_ADDR'] ?? '';
if (!empty($config['trust_cloudflare']) && isset($_SERVER['HTTP_CF_CONNECTING_IP']) && filter_var($_SERVER['HTTP_CF_CONNECTING_IP'], FILTER_VALIDATE_IP)) {
    $clientIp = $_SERVER['HTTP_CF_CONNECTING_IP'];
}

$headers = [
    'Accept: application/json',
    'X-Proxy-Key: ' . $PROXY_KEY,
    'X-Forwarded-For: ' . $clientIp,
    'X-Forwarded-Proto: https',
    'User-Agent: ' . substr($_SERVER['HTTP_USER_AGENT'] ?? 'BarVIP-App', 0, 200),
    'Expect:',   // جلوی تأخیر 100-continue را می‌گیرد
];
if ($auth !== '') $headers[] = 'Authorization: ' . $auth;
if ($body !== '') $headers[] = 'Content-Type: ' . ($_SERVER['CONTENT_TYPE'] ?? 'application/json; charset=utf-8');

// ---- ارسال به سرور ----
$url = $UPSTREAM . '/' . $path;
$qs  = $_SERVER['QUERY_STRING'] ?? '';
if ($qs !== '') $url .= '?' . $qs;

$ch = curl_init($url);
curl_setopt_array($ch, [
    CURLOPT_CUSTOMREQUEST  => $method,
    CURLOPT_HTTPHEADER     => $headers,
    CURLOPT_RETURNTRANSFER => true,
    CURLOPT_HEADER         => false,
    CURLOPT_FOLLOWLOCATION => false,
    CURLOPT_CONNECTTIMEOUT => 5,
    CURLOPT_TIMEOUT        => 20,
    CURLOPT_SSL_VERIFYPEER => true,
    CURLOPT_SSL_VERIFYHOST => 2,
    CURLOPT_ENCODING       => '',      // gzip در صورت پشتیبانی
]);
if ($body !== '') curl_setopt($ch, CURLOPT_POSTFIELDS, $body);

$response = curl_exec($ch);
if ($response === false) {
    $err = curl_error($ch);
    curl_close($ch);
    error_log('[barvip-proxy] upstream error: ' . $err);
    fail(502, 'upstream_unavailable', 'سرور در دسترس نیست؛ کمی بعد دوباره امتحان کنید.');
}
$status = (int)curl_getinfo($ch, CURLINFO_RESPONSE_CODE);
$ctype  = (string)curl_getinfo($ch, CURLINFO_CONTENT_TYPE);
curl_close($ch);

// ---- برگرداندن پاسخ ----
http_response_code($status ?: 502);
if ($ctype !== '' && stripos($ctype, 'application/json') === 0) header('Content-Type: ' . $ctype);
if ($status === 204) exit;
echo $response;
