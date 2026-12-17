# راه‌اندازی سرور برای Mosi VPN

در Mosi VPN گوشی نقش **entry** (ورودی) و سرور خارج نقش **exit** (خروجی) را دارد. برنامهٔ
اندروید با هستهٔ Rakhsh از گوشی به سرور تونل `wss` می‌زند و ترافیک اینترنت را از سرور عبور
می‌دهد. در پایان این راهنما یک فایل `entry.toml` دارید که در برنامه وارد می‌کنید.

## ۱) پیش‌نیازها

- یک سرور مجازی (VPS) خارج از ایران با IPv4 عمومی و دسترسی `root` (Ubuntu 22.04/24.04 یا
  Debian 11/12 توصیه می‌شود).
- یک پورت TCP باز و آزاد روی سرور، مثلاً `443` یا `7000`. اگر پورت `443` روی سرور اشغال است
  (وب‌سرور و...)، پورت دیگری مثل `8443` یا `7000` بردارید.
- یک نام دامنهٔ معتبر برای SNI؛ لازم نیست دامنه مال شما باشد. پیش‌فرض `www.cloudflare.com`
  مناسب است. آی‌پی، URL یا `host:port` ندهید.
- Mosi VPN نسخهٔ `0.3.0` یا جدیدتر روی گوشی.

## ۲) نصب Rakhsh و ساخت کانفیگ‌ها روی سرور

دو روش دارید: روش دستی (پیشنهادی، چون مستقیم `entry.toml` را می‌دهد) یا اسکریپت تعاملی
Rakhsh. هر دو در نهایت یک جفت کانفیگ هماهنگ می‌سازند.

### روش الف) دستی و دقیق (پیشنهادی)

روی سرور exit با کاربر `root`:

#### ۲-۱) دانلود باینری Rakhsh

```bash
ARCH=$(uname -m)
case "$ARCH" in
  x86_64|amd64)  ASSET=rakhsh-x86_64-unknown-linux-musl ;;
  aarch64|arm64) ASSET=rakhsh-aarch64-unknown-linux-musl ;;
  *) echo "معماری $ARCH؛ باینری مناسب را از صفحهٔ Releases مخزن Rakhsh دانلود کنید"; exit 1 ;;
esac

curl -fsSL -o /usr/local/bin/rakhsh \
  "https://github.com/CluvexStudio/rakhsh/releases/latest/download/$ASSET"
chmod 755 /usr/local/bin/rakhsh
rakhsh --version
```

اگر معماری سرور `armv7`، `i686`، `riscv64` و... است، نام فایل مناسب را از
[Releases مخزن Rakhsh](https://github.com/CluvexStudio/rakhsh/releases) بردارید.

#### ۲-۲) ساخت جفت کانفیگ entry و exit

`<SERVER_IP>` را با آی‌پی عمومی سرور و `<PORT>` را با پورت انتخابی عوض کنید
(مثلاً `203.0.113.10:443`):

```bash
mkdir -p /etc/rakhsh
rakhsh init \
  --tunnel-addr <SERVER_IP>:<PORT> \
  --carrier wss \
  --sni www.cloudflare.com \
  --direct \
  --proxy 127.0.0.1:1080 \
  --lanes 4 \
  --resume \
  > /root/rakhsh-init.txt
chmod 600 /root/rakhsh-init.txt
```

نکات مهم:

- **`--direct` حتماً لازم است**: در این حالت گوشی به سرور وصل می‌شود
  (`dial = "entry"` و `tunnel_connect`). حالت پیش‌فرض Rakhsh برعکس است و برای گوشی کار
  نمی‌کند.
- **`--proxy 127.0.0.1:1080` حتماً لازم است**: بخش `[[inbound]]` با نوع `mixed` روی
  `127.0.0.1:1080` را می‌سازد که Mosi VPN منتظرش است.
- `--resume` اختیاری است و برای حفظ اتصال‌ها هنگام افتادن لِین روی شبکهٔ موبایل مفید است.
- `--split-iran` را اضافه نکنید؛ به فایل `/etc/rakhsh/iran.txt` اشاره می‌کند که روی گوشی
  وجود ندارد.
- هر دو کانفیگ یک `token`، یک `ws_path`/`ws_credential` و SNI یکسان دارند و کلیدهایشان جفت
  است؛ آن‌ها را با هم نگه دارید و دستی تغییر ندهید.

#### ۲-۳) جدا کردن دو نیمه و اعتبارسنجی

```bash
awk '/^########## exit/{s=1;next} s' /root/rakhsh-init.txt > /etc/rakhsh/exit.toml
awk '/^########## entry/{s=1;next} /^########## exit/{s=0} s' /root/rakhsh-init.txt > /root/mosi-entry.toml
chmod 600 /etc/rakhsh/exit.toml /root/mosi-entry.toml

rakhsh check -c /etc/rakhsh/exit.toml
rakhsh check -c /root/mosi-entry.toml
```

خروجی هر دو باید `config OK` بدهد؛ یکی `role exit` و دیگری `role entry` است. اگر هشدار
`rule_file ... not loaded` دیدید، کانفیگ با `--split-iran` ساخته شده؛ دوباره بدون آن بسازید.

#### ۲-۴) باز کردن پورت در فایروال

پورت TCP انتخابی را هم در فایروال خود سرور و هم در فایروال/security group پنل ارائه‌دهندهٔ
VPS باز کنید:

```bash
ufw allow <PORT>/tcp
# اگر ufw ندارید، همین پورت TCP را با ابزار فایروال سرور یا پنل ارائه‌دهنده باز کنید.
```

#### ۲-۵) نصب به‌عنوان سرویس systemd

```bash
rakhsh install -c /etc/rakhsh/exit.toml --name rakhsh
systemctl status rakhsh --no-pager
```

بررسی‌های تکمیلی:

```bash
ss -lntp | grep ':443'   # یا پورت انتخابی شما
journalctl -u rakhsh -n 50 --no-pager
rakhsh status -c /etc/rakhsh/exit.toml
```

### روش ب) اسکریپت نصب تعاملی Rakhsh (جایگزین)

روی سرور exit:

```bash
bash <(curl -fsSL https://raw.githubusercontent.com/CluvexStudio/rakhsh/main/install.sh)
```

در منو `1` (Create a new tunnel) را بزنید و به سؤال‌ها این‌طور پاسخ دهید:

| سؤال | پاسخ |
|---|---|
| This server is the… | `2` (exit) |
| Carrier | `1` (wss) |
| SNI / fake host | `www.cloudflare.com` |
| Fallback carriers | Enter (خالی) |
| Data protection | `1` (full) |
| Stream resumption | دلخواه (`y` یا `n`) |
| Tunnel mode | **`2` (direct)** |
| Public address of the exit | `<SERVER_IP>:<PORT>` |
| Forwarded ports | Enter (خالی) |
| Expose a proxy on the entry? | **`y`** |
| Proxy listen address | Enter (`127.0.0.1:1080`) |
| Iranian sites direct…? | **`n`** |
| Parallel lanes | `4` |

اسکریپت خودش سرویس `rakhsh.service` را نصب می‌کند و کانفیگ exit را در
`/etc/rakhsh/config.toml` می‌نویسد. در انتها یک خط `--join rakhsh://<BASE64>` چاپ می‌کند که
نیمهٔ `entry` به‌صورت base64 داخل آن است. فقط بخش `<BASE64>` (بعد از `rakhsh://` و قبل از
`#` احتمالی) را کپی کنید و روی سرور اجرا کنید:

```bash
echo '<BASE64>' | base64 -d > /root/mosi-entry.toml
chmod 600 /root/mosi-entry.toml
rakhsh check -c /root/mosi-entry.toml
```

پورت TCP را مثل مرحلهٔ ۲-۴ در فایروال باز کنید. لینک `--join` هم مثل خود کانفیگ حساس است؛
آن را جایی منتشر نکنید.

## ۳) انتقال کانفیگ entry به گوشی

فایل `/root/mosi-entry.toml` روی سرور همان کانفیگی است که باید در Mosi VPN وارد شود. محتوای
آن را ببینید:

```bash
cat /root/mosi-entry.toml
```

باید شامل این‌ها باشد:

- `role = "entry"`
- `dial = "entry"` و `tunnel_connect = "<SERVER_IP>:<PORT>"`
- بخش `[[inbound]]` با `type = "mixed"` و `listen = "127.0.0.1:1080"`
- `carrier = "wss"` و `sni`/`ws_path`/`ws_credential` هماهنگ با کانفیگ exit

تمام متن فایل را کپی کنید و در Mosi VPN بچسبانید (یا فایل را با `scp`/روش دلخواه به گوشی
منتقل کنید و در برنامه import کنید)، بعد **Connect** را بزنید و اجازهٔ VPN اندروید را تأیید
کنید.

پس از انتقال، نسخهٔ موقت روی سرور را پاک کنید:

```bash
shred -u /root/mosi-entry.toml /root/rakhsh-init.txt
```

فایل `entry.toml` شامل کلید خصوصی و توکن است؛ آن را در چت عمومی، گیت‌هاب یا جای ناامن
نگذارید. اگر لو رفت، با اجرای دوبارهٔ `rakhsh init` یک جفت تازه بسازید و کانفیگ exit و گوشی
را عوض کنید.

## ۴) عیب‌یابی

- **`Tunnel did not open 127.0.0.1:1080` در برنامه**: کانفیگ entry بخش `[[inbound]]` با
  `type = "mixed"` و `listen = "127.0.0.1:1080"` را ندارد یا پورت را عوض کرده‌اید. آن را با
  `--proxy 127.0.0.1:1080` دوباره بسازید و `listen` را تغییر ندهید.
- **اصلاً وصل نمی‌شود / تایم‌اوت**: پورت TCP در فایروال سرور یا پنل VPS باز نیست،
  `tunnel_connect` با آی‌پی/پورت درست سرور هماهنگ نیست، یا سرویس بالا نیست
  (`systemctl status rakhsh` و `journalctl -u rakhsh -n 100 --no-pager`). از یک سیستم دیگر
  با `nc -vz <SERVER_IP> <PORT>` باز بودن پورت را تست کنید.
- **وصل می‌شود ولی بعضی سایت‌ها باز نمی‌شوند**: در تنظیمات Mosi گزینهٔ **Route IPv6** را
  خاموش نگه دارید (سرور exit معمولاً IPv6 ندارد) و در صورت نیاز MTU را روی `1400` بگذارید.
- **تغییر آی‌پی یا پورت سرور**: کافی است در `/etc/rakhsh/exit.toml` مقدار `tunnel_listen` و
  در کانفیگ گوشی `tunnel_connect` را هماهنگ کنید و سرویس را ری‌استارت بزنید
  (`systemctl restart rakhsh`)؛ یا با `rakhsh init` جفت تازه بسازید.
- **خطای `role` یا کلید نامعتبر در `rakhsh check`**: فایل entry و exit باید از یک اجرای
  `rakhsh init` باشند؛ آن‌ها را با هم جابه‌جا نکنید.
