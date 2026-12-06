# DewM & MiniDew (by NomeDesu)

> **DewM v2.5.0 + MiniDew v2.5.0 — แอปจัดการม็อด Stardew Valley บน Android + ตัวรันม็อดจริงสไตล์ SMAPI Launcher บน .NET 9 Android (ฝัง SMAPI Android 4.5.2.1 + ชุดม็อดภาษาไทยพร้อมติดตั้งในตัว + ล้างโฟลเดอร์ SMAPI Installer แปลกปลอมอัตโนมัติ)**
> พัฒนาโดย **NomeDesu** | เวอร์ชันล่าสุด **DewM v2.5.0 / MiniDew v2.5.0 / MinimalModLoader v2.5.0**

![DewM](https://img.shields.io/badge/DewM-v2.5.0-2E7D32?labelColor=0E1316)
![MiniDew](https://img.shields.io/badge/MiniDew-v2.5.0_(Black_%26_Mint)-4FFFB0?labelColor=0E1316)
![SMAPI](https://img.shields.io/badge/Built--in_SMAPI-4.5.2.1_(SDV_1.6.15.3)-00C853?labelColor=0E1316)
![ThaiModPack](https://img.shields.io/badge/Built--in_Thai_Mod_Pack-3_Mods_(Offline)-00BFA5?labelColor=0E1316)
![Android](https://img.shields.io/badge/Android-9--16_(arm64)-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7F52FF?logo=kotlin&logoColor=white)
![.NET](https://img.shields.io/badge/.NET-9.0_Android-512BD4?logo=dotnet&logoColor=white)
![License](https://img.shields.io/badge/MiniDew_Runner-GPL--3.0-blue)

---

## โครงสร้างการทำงานแบบ 2 แอป (DewM + MiniDew)

1. **DewM (`com.nomedesu.dewm`) — แอปศูนย์รวมจัดการและดาวน์โหลดม็อด**
   - **เว็บเบราว์เซอร์โหลดม็อดในตัว (ไม่ต้องใช้ Nexus API Key)**: เปิด Nexus Mods / ModDrop ล็อกอินบัญชีตัวเอง ดักจับ `.zip` พร้อมคัดกรองไฟล์ก่อนแตกเข้าโฟลเดอร์ `/storage/emulated/0/DewM/Mods` อัตโนมัติ (บล็อกไฟล์ PC SMAPI Installer เช่น `SMAPI 4.5.2 installer` และไฟล์ที่ไม่มี `manifest.json` พร้อมแยกไฟล์ SMAPI Android API ไปยัง `DewM/SMAPI` ให้เอง)
   - **จัดการม็อดสำหรับ Android 11–16 + ล้างโฟลเดอร์แปลกปลอมอัตโนมัติ**: เปิด/ปิดม็อด, ตรวจ Dependency/UniqueID ซ้ำ, โปรไฟล์ม็อด, สำรอง/กู้คืน, และตรวจลบโฟลเดอร์ `SMAPI * installer` ที่หลงค้างใน `Mods/` อัตโนมัติอย่างปลอดภัย
   - **ติดตั้ง MiniDew (ขั้นที่ 1)**: ติดตั้งแอป **MiniDew** (`com.nomedesu.minidew`) โลโก้ไก่ดำมิ้นได้จากใน DewM ทันที (ฝังไฟล์เซ็นชื่อ Release คีย์เดียวกับตัวแยก) พร้อมตัวตรวจสุขภาพ APK 16KB / POCO HyperOS
   - **ติดตั้ง SMAPI Android `4.5.2.1` แบบออฟไลน์ในตัว + โหลดจากเว็บ (ขั้นที่ 2)**: ฝังไฟล์ `SMAPI-Android-4.5.2.1-(1796557080).zip` (คอมไพล์ตรงกับ Stardew Valley `1.6.15.3`, Android 11+) ไว้ในแอปพร้อมปุ่มติดตั้งออฟไลน์ ส่งต่อเข้า MiniDew ผ่าน `FileProvider` URI (ไม่ต้องเปิด All Files Access ล่วงหน้า) รวมถึงยังดาวน์โหลดเวอร์ชันใหม่จากเว็บ `NRTnarathip/SMAPI-Android-1.6` หรือเลือกไฟล์ `.zip` เองได้
   - **ชุดม็อดภาษาไทยในตัวพร้อมติดตั้ง 1 คลิก (ขั้นที่ 3 & หน้าจัดการม็อด)**: ฝังไฟล์ครบชุดแบบออฟไลน์ทั้ง `Content Patcher 2.8.1`, `Thai Font Adjuster 1.0.2`, และ `Stardew Valley - THAI 2.5.3` กดแตกไฟล์ติดตั้งเข้า `/storage/emulated/0/DewM/Mods` (หรือ SAF) ได้ทันที

2. **MiniDew (`com.nomedesu.minidew`) — แอปตัวรันม็อดสไตล์ SMAPI Launcher (`.NET 9 Android`)**
   - พัฒนาบนฐานโอเพ่นซอร์ส **GPL-3.0 `NRTnarathip/SMAPI-Android-Launcher`** ด้วย **.NET 9 for Android (`net9.0-android`)** + Custom Mono Runtime (`libmonosgen-2.0.so` 16KB aligned) + Harmony / MonoMod + AssemblyStore v2
   - **ฝัง SMAPI Android `4.5.2.1` (SDV `1.6.15.3`) ในตัวพร้อมติดตั้งอัตโนมัติ**: ติดตั้ง/อัปเกรด SMAPI ให้อัตโนมัติตั้งแต่เปิดแอปครั้งแรก และกู้คืนให้อัตโนมัติก่อนกด **Play Game** หากไฟล์หาย
   - **ระบบกัน Error `Skipped mods: SMAPI installer` อัตโนมัติ**: ตรวจล้างโฟลเดอร์ `SMAPI * installer` / SMAPI API ที่หลุดเข้าไปอยู่ใน `Mods/` อัตโนมัติตอนเปิดแอปและก่อนเข้าเกม พร้อมป้องกันการติดตั้งไฟล์ที่ไม่ใช่ม็อดผ่านปุ่ม `+ Add`
   - **ฝังชุดม็อดภาษาไทยครบ 3 ไฟล์ในตัวพร้อมติดตั้ง 1 คลิก (Offline)**: มีการ์ด **Thai Mod Pack (Offline)** บนหน้าแรกและปุ่ม **`+ Thai`** ในหน้า Mods สำหรับติดตั้ง/ซ่อมแซม/เปิดใช้งาน `Content Patcher 2.8.1`, `Thai Font Adjuster 1.0.2`, และ `Stardew Valley - THAI 2.5.3` เข้าโฟลเดอร์ Mods ที่ใช้งานอยู่ได้ทันทีโดยไม่ต้องต่อเน็ต
   - **ตัวเลือกไฟล์ SAF + แตกไฟล์รุ่นใหม่สำหรับ Android 11–16 / HyperOS**: แก้ปัญหา `Selected zip does not contain StardewModdingAPI for Android` ด้วย `ACTION_OPEN_DOCUMENT` → cache, รองรับ `.zip`/`.rar`/`.7z`, ไฟล์ `.zip` ซ้อนกัน (`zip-in-zip`), เส้นทาง `\` จาก Windows, รับ `content://` URI จาก DewM และมีปุ่ม **Auto Download SMAPI** จาก GitHub 1 คลิก
   - **รันม็อดจริงในเกม Stardew Valley 1.6.15+**: โคลนและแพตช์แอสเซมบลีจากตัวเกมแท้ (`com.chucklefish.stardewvalley` / Samsung Galaxy Store) โหลด **SMAPI API (`.zip`)** และรันม็อด C# / Content Patcher สดในเกม
   - **เชื่อมต่อโฟลเดอร์ `/storage/emulated/0/DewM/Mods` โดยตรงบน Android 11+**: รองรับทั้งในตัว SMAPI `4.5.2.1` และ Harmony Hook บน `SMAPI SCore` ให้อ่านม็อดตรงจาก `/DewM/Mods` (เมื่ออนุญาต All Files Access) และซิงก์ไฟล์บันทึก `SMAPI-latest.txt` มายัง `/DewM/Logs/MiniDew-latest.txt` เพื่อให้ DewM เปิดดู Log ได้ทันที
   - **ดีไซน์โทนดำมิ้น + โลโก้ไก่สีดำมิ้น (Black & Mint Chicken)** พร้อมปุ่มลัดเปิดกลับไปยัง DewM

---

## การกำหนดเวอร์ชัน (Versioning Policy)
- อัปเดตเวอร์ชันเพิ่มทีละ `+0.1` ต่อการปล่อยอัปเดต (`v2.0.0` → `v2.1.0` → `v2.2.0` → `v2.3.0` → `v2.4.0` → **`v2.5.0`**)

---

## โครงสร้างโปรเจกต์

```text
DewM/
├── android/
│   └── app/                  # DewM v2.5.0 (com.nomedesu.dewm) — Mod Browser, Mod Manager, MiniDew Installer, Built-in SMAPI 4.5.2.1 & Built-in Thai Mod Pack
├── minidew-launcher/         # MiniDew v2.5.0 (com.nomedesu.minidew) — .NET 9 Android Mod Runner + Built-in SMAPI 4.5.2.1 + Built-in Thai Mod Pack (GPL-3.0)
├── src/                      # MinimalModLoader Core v2.5.0 (.NET 8) + APK 16KB Compatibility Analyzer CLI
├── samples/
├── tests/MinimalModLoader.Tests/   # xUnit 16/16 Passing
└── MinimalModLoader.sln
```

---

## วิธี Build จากซอร์สโค้ด

```powershell
# 1) Build & Test MinimalModLoader v2.5.0 (.NET 8)
dotnet test MinimalModLoader.sln

# 2) Build MiniDew v2.5.0 (.NET 9 Android — ต้องติดตั้ง .NET 9 SDK + android workload + custom libmonosgen-2.0.so + DependenciesDll)
dotnet build minidew-launcher/Launcher/Launcher.csproj -c Release -p:_AndroidTargetingPackId=35 -p:_AndroidRuntimePackId=35

# 3) Build DewM v2.5.0 (Android)
cd android
./gradlew :app:assembleRelease
```

---

## ลิขสิทธิ์และเครดิตโอเพ่นซอร์ส (Credits & License)
- ตัวรันม็อด **MiniDew** (`minidew-launcher/`) พัฒนาต่อยอดจากโปรเจกต์โอเพ่นซอร์ส **[NRTnarathip/SMAPI-Android-Launcher](https://github.com/NRTnarathip/SMAPI-Android-Launcher)** ภายใต้สัญญาอนุญาต **GNU General Public License v3.0 (GPL-3.0)**
- รองรับและรวมบิลด์ **SMAPI Android 4.5.2.1** จาก **[NRTnarathip/SMAPI-Android-1.6](https://github.com/NRTnarathip/SMAPI-Android-1.6)** และ **[Pathoschild/SMAPI](https://github.com/Pathoschild/SMAPI)**
- ไม่มีการแจกจ่ายหรือฝังไฟล์ตัวเกม Stardew Valley แต่อย่างใด ผู้ใช้ต้องติดตั้งตัวเกมแท้จาก Google Play Store หรือ Samsung Galaxy Store
