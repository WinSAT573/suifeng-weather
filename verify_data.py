#!/usr/bin/env python3
"""Data-layer verification against live CMA endpoints.

Mirrors the app's parsing rules: 9999 missing-value filtering and stale
forecast interception (first daily date must be today, Asia/Shanghai).
"""
import json
import urllib.error
import urllib.request
from datetime import datetime
from zoneinfo import ZoneInfo

BASE = "https://weather.cma.cn"


def get(path):
    req = urllib.request.Request(BASE + path, headers={"User-Agent": "Mozilla/5.0"})
    with urllib.request.urlopen(req, timeout=20) as r:
        return json.load(r)


def num(v):
    if v is None or v >= 9999 or v <= -9999:
        return None
    return v


def check(station_id, expect_stale=False):
    view = get(f"/api/weather/view?stationid={station_id}")["data"]
    hourly = get(f"/api/hourly/{station_id}")["data"]
    today = datetime.now(ZoneInfo("Asia/Shanghai")).strftime("%Y/%m/%d")
    daily = view.get("daily") or []
    first_date = daily[0]["date"] if daily else None
    stale = first_date is not None and first_date != today
    now = view["now"]
    print(f"[{station_id}] {view['location']['name']} temp={num(now['temperature'])} "
          f"feels={num(now['feelst'])} humidity={num(now['humidity'])} "
          f"daily={len(daily)} first={first_date} today={today} stale={stale} "
          f"alarms={len(view.get('alarm') or [])} hourly_days={len(hourly)}")
    assert num(9999) is None and num(9999.0) is None, "9999 filter broken"
    assert stale == expect_stale, f"stale mismatch: got {stale}, want {expect_stale}"
    if not stale:
        assert len(daily) == 7, "expected 7 daily entries"
        assert hourly and hourly[0]["list"], "hourly empty"
    return view



# --- city search + global + extended forecast checks (0.1.4) ---
def om_get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "SuifengWeather-verify"})
    try:
        with urllib.request.urlopen(req, timeout=20) as r:
            return json.load(r)
    except urllib.error.HTTPError as e:
        if e.code == 429:  # shared egress IP daily limit; phone IP unaffected
            print("SKIP Open-Meteo check: 429 daily limit on this egress IP")
            return None
        raise


def check_cities():
    # Domestic built-in catalog ids (上海=徐家汇58367 etc.) must return weather.
    for name, sid in [("上海", "58367"), ("北京", "54511"), ("广州", "59287"),
                      ("深圳", "59493"), ("成都", "S1003"), ("南昌", "58606")]:
        view = get(f"/api/weather/view?stationid={sid}")["data"]
        assert view["now"]["temperature"] is not None, f"{name} no temp"
        print(f"city {name} [{sid}] {view['location']['name']} temp={view['now']['temperature']} daily={len(view.get('daily') or [])}")
    # Global built-in coords via Open-Meteo, 16 days.
    for name, lat, lon, tz in [("东京", 35.6895, 139.6917, "Asia/Tokyo"),
                               ("纽约", 40.7128, -74.0060, "America/New_York"),
                               ("伦敦", 51.5074, -0.1278, "Europe/London")]:
        import urllib.parse
        d = om_get("https://api.open-meteo.com/v1/forecast?latitude=%s&longitude=%s"
                   "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min"
                   "&timezone=%s&forecast_days=16" % (lat, lon, urllib.parse.quote(tz)))
        if d is None: continue
        assert d["current"]["temperature_2m"] is not None
        assert len(d["daily"]["time"]) == 16, f"{name} daily != 16"
        print(f"city {name} [Open-Meteo] temp={d['current']['temperature_2m']} daily=16 tz={d['timezone']}")
    # Extended days 8-16 for a CMA city (Nanchang coords).
    d = om_get("https://api.open-meteo.com/v1/forecast?latitude=28.68&longitude=115.86"
               "&daily=temperature_2m_max,temperature_2m_min&timezone=Asia%2FShanghai&forecast_days=16")
    if d is None: return
    assert len(d["daily"]["time"]) == 16
    print("extended 南昌 daily=16, day8-16:", d["daily"]["time"][7], "->", d["daily"]["time"][-1])

if __name__ == "__main__":
    check("58606")                      # Nanchang: fresh
    check("57687", expect_stale=True)   # Changsha: forecast stuck at 2026/10/22
    results = get("/api/autocomplete?q=%E4%B9%9D%E6%B1%9F")["data"]
    print("search 九江 ->", results[:2])
    assert any(r.startswith("58502|") for r in results), "Jiujiang 58502 not found"
    check_cities()
    print("ALL CHECKS PASSED")
