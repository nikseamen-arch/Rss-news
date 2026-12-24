"""Проходит по экранам приложения в эмуляторе и сохраняет снимки."""
import re, subprocess, sys, time, os
import xml.etree.ElementTree as ET
PKG = "com.premiumnews.reader"; OUT = sys.argv[1]; os.makedirs(OUT, exist_ok=True)
def adb(*a, raw=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=120); return r.stdout if raw else r.stdout.decode(errors="replace")
def shot(name): open(f"{OUT}/{name}.png", "wb").write(adb("exec-out", "screencap", "-p", raw=True)); print("SCREEN", name, "::", texts()[:900])
def nodes():
    for _ in range(4):
        adb("shell", "uiautomator", "dump", "/sdcard/u.xml"); x = adb("shell", "cat", "/sdcard/u.xml")
        try: return list(ET.fromstring(x).iter("node"))
        except ET.ParseError: time.sleep(2)
    return []
def tap(text, exact=True, last=False):
    hit = [n for n in nodes() for v in (n.get("text"), n.get("content-desc")) if v and (v == text if exact else text in v)]
    if not hit: print("NOT FOUND", text); return False
    a, b, c, d = map(int, re.findall(r"\d+", hit[-1 if last else 0].get("bounds"))); adb("shell", "input", "tap", str((a+c)//2), str((b+d)//2)); time.sleep(2.5); return True
def back(): adb("shell", "input", "keyevent", "4"); time.sleep(2)
def alive(where):
    if not adb("shell", "pidof", PKG).strip(): print("CRASHED at", where); print(adb("logcat", "-d", "-b", "crash")); sys.exit(1)
def texts(): return " | ".join(n.get("text") for n in nodes() if n.get("text"))
adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
adb("shell", "am", "start", "-W", "-n", PKG + "/com.premiumnews.dashboard.MainActivity")
for _ in range(12):
    time.sleep(10)
    if " новых " in texts(): break
alive("start"); time.sleep(10); shot("01-home")
adb("shell", "input", "swipe", "500", "1700", "500", "700", "400"); time.sleep(2); shot("02-list")
adb("shell", "input", "tap", "450", "1300"); time.sleep(4); shot("03-reader")
if tap("Загрузить полностью", exact=False): time.sleep(12)
adb("shell", "input", "swipe", "500", "1700", "500", "1000", "400"); time.sleep(1); shot("04-reader-full"); before = texts()
adb("shell", "wm", "size", "1968x2184"); time.sleep(6); alive("unfold"); shot("05-unfolded")
adb("shell", "wm", "size", "reset"); time.sleep(6); alive("fold"); shot("06-folded-back"); print("reader kept:", "MISSING" if "Главная" in texts() else "yes")
tap("Аа"); shot("07-type"); back(); back(); shot("08-after-back")
# Экран «Источники» должен показывать результат для каждой ленты.
for i, name in enumerate(["Категории", "Избранное", "Источники", "Настройки"]): tap(name, last=True); alive(name); shot(f"1{i}-{name}")
for i, name in enumerate(["Трафик и загрузка", "Внешний вид", "Лента", "Виджеты", "Уведомления", "AI-резюме", "Резервная копия"]):
    tap(name); alive(name); shot(f"2{i}-{name}")
    if name == "Внешний вид": tap("Только текст")
    back()
tap("Главная", last=True); shot("30-text-only")
adb("shell", "wm", "size", "1968x2184"); time.sleep(6); shot("31-text-unfolded"); tap("Настройки", last=True); shot("32-settings-unfolded"); adb("shell", "wm", "size", "reset"); time.sleep(4)
alive("end"); crash = adb("logcat", "-d", "-b", "crash"); print("crash log:", crash[-3000:] or "пусто")
if PKG in crash: sys.exit(1)
