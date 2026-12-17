# 氣象小工具（cwa-weather-widget）

Android 桌面天氣小工具，資料來自交通部中央氣象署。

- 自動依目前位置顯示所在鄉鎮的天氣
- 目前天氣、實際與體感溫度、降雨機率、今日高低溫
- 未來 3～5 天預報，依小工具尺寸（2×1～4×2）自動排版
- 顏色跟隨桌布與深淺色模式（Material You）

## 安裝

1. 需要 Android 12 以上。到 [Releases](../../releases) 下載最新的 APK 並安裝。
2. 到[氣象資料開放平臺](https://opendata.cwa.gov.tw/)免費註冊並取得授權碼，貼到 App 的設定頁。
3. 允許位置權限，並設為「一律允許」。
4. 把小工具加到桌面。

當前資訊約每 15 分鐘更新，預報約每 30 分鐘更新。手機閒置或省電時，系統可能延後。沒有網路時會等網路恢復再更新；短暫連不上會先自動重試幾次，仍失敗才顯示「離線」。

授權碼與位置只存在手機內。位置在手機內換算成鄉鎮，不會傳出；授權碼只會傳給氣象署。

## 資料怎麼算的

| 項目 | 來源 |
|---|---|
| 目前溫度與體感溫度 | 依序採用：氣象署網站的鄉鎮即時資料、鄰近測站觀測（O-A0001-001、O-A0003-001，體感溫度以氣象署公式計算）、鄉鎮 3 天預報。兩個數字一定來自同一個來源 |
| 目前降雨機率 | 鄉鎮 3 天預報（F-D0047） |
| 今日高低溫 | 已觀測到的極值，加上今天剩餘時段的預報 |
| 多日預報 | 鄉鎮 1 週預報。氣象署只提供 3 天內的降雨機率，之後顯示「—」 |

## 自行編譯

需要 JDK 17 與 Android SDK：

```
./gradlew testDebugUnitTest assembleDebug
```

推送到 `main` 會由 GitHub Actions 編譯。設定 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD` 兩個 Secret 後，會簽章並發布到 Releases（金鑰別名為 `cwaweather`，金鑰密碼與 keystore 密碼相同）。

## 資料授權

- 天氣資料：交通部中央氣象署，[政府資料開放授權條款－第 1 版](https://data.gov.tw/license)
- 鄉鎮界線：內政部，取自 [taiwan-atlas](https://github.com/dkaoster/taiwan-atlas)（MIT License, Copyright (c) 2020 Daniel Kao），由 `tools/build_towns.py` 轉檔
