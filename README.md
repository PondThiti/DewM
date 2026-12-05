# DewM & MiniDew (by NomeDesu)

> **DewM v2.1.0 + MiniDew v1.0.0 — แอปจัดการม็อด Stardew Valley บน Android, ตัวสร้าง APK รันม็อด MiniDew (ไม่ใช้ SMAPI) และเอนจิน MinimalModLoader v2.1.0**
> พัฒนาโดย **NomeDesu** | เวอร์ชันล่าสุด **DewM v2.1.0 / MiniDew v1.0.0 / MinimalModLoader v2.1.0**

![DewM](https://img.shields.io/badge/DewM-v2.1.0-2E7D32?labelColor=0E1316)
![Android](https://img.shields.io/badge/Android-8.0--16_(16KB_Safe)-3DDC84?logo=android&logoColor=white)
![MiniDew](https://img.shields.io/badge/MiniDew-v1.0.0_(Black_%26_Mint)-4FFFB0?labelColor=0E1316)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7F52FF?logo=kotlin&logoColor=white)
![.NET](https://img.shields.io/badge/.NET-8.0-512BD4?logo=dotnet&logoColor=white)
![C#](https://img.shields.io/badge/C%23-12-239120?logo=csharp&logoColor=white)

---

## จุดเด่นของ DewM v2.1.0 & MiniDew v1.0.0

1. **MiniDew (`com.nomedesu.minidew`) — ตัวโหลดม็อด APK ของเราเอง (ไม่ต้องใช้ SMAPI แล้ว!)**
   - ขับเคลื่อนด้วยเอนจิน **MinimalModLoader v2.1.0** พร้อมไอคอน **ไก่พิกเซลสีดำมิ้น (Black & Mint Chicken)** สไตล์ Stardew Valley
   - **สร้างและติดตั้ง `MiniDew-v1.0.0.apk` ได้จากใน Dew-M แบบออฟไลน์ 100%** พร้อมฝังชุดคอนฟิกม็อด, เอนจิน `MinimalModLoader.*.dll`, จัดเรียง ZIP แบบ **16KB Page Alignment** (`AlignedApkZipWriter`), เซ็นชื่อ v1+v2+v3 (`apksig`), และบันทึกสำเนาไว้ที่ `/storage/emulated/0/DewM/Builds/MiniDew-v1.0.0.apk`
   - หน้าต่าง **MiniDew Console แบบ StardewModdingAPI บน PC** (สีดำมิ้น, แยกสี `[INFO]` / `[TRACE]` / `[WARN]` / `[ERROR]` / `[ALERT]`, พิมพ์คำสั่ง `help`, `list`, `diag`, `reload`, `launch`, `clear`, และเขียนไฟล์บันทึก `/storage/emulated/0/DewM/Logs/MiniDew-latest.txt`)

2. **รองรับทุกเครื่องรวมถึง Xiaomi POCO X8 Pro / HyperOS / Android 14–16 (16KB Page Size)**
   - **ตัวตรวจสอบสุขภาพ APK & 16KB (`ApkCompatibilityInspector` / `AndroidApkCompatibilityAnalyzer`)**: ตรวจสอบ ELF64 `PT_LOAD` (`>= 0x4000`), การจัดเรียง `.so` 16KB ใน ZIP, ไลบรารี `.so` ที่ถูกบีบอัด, และตรวจจับไฟล์แทรกที่ทำให้เกมเด้ง (เช่น `libAPKVISION.so` แบบ 4KB + DobbyHook หรือ `libstub.so`)
   - **Hardening Manifest**: ตั้งค่า `android:allowNativeHeapPointerTagging="false"`, `android:largeHeap="true"`, `android:resizeableActivity="true"`, `android.max_aspect=3.0` และจัดเรียง native `.so` แบบ 16KB เต็มรูปแบบ

3. **เว็บเบราว์เซอร์โหลดม็อดในตัว (ไม่ต้องใช้ Nexus API Key)**
   - เปิด **Nexus Mods** / **ModDrop** ล็อกอินบัญชีของตัวเองในแอป ดักจับลิงก์ `.zip` และแตกเข้าโฟลเดอร์ `/storage/emulated/0/DewM/Mods` อัตโนมัติ

4. **โฟลเดอร์เก็บและอ่านม็อดสำหรับ Android 11–16**
   - ทั้ง **DewM** และ **MiniDew** อ่าน/เขียนโดยตรงที่ `/storage/emulated/0/DewM/Mods` นอก `/Android/data` (รองรับเปิด/ปิดม็อดด้วย `.`, นำเข้า `.zip`, เช็ก Dependency / UniqueID ซ้ำ, โปรไฟล์ม็อด, สำรองและกู้คืน)

5. **MinimalModLoader Core v2.1.0 (C# / .NET 8)**
   - `ModScanner`, `DependencyResolver`, `ModAssemblyLoadContext`, `AssetManager`, `ModEventBus`, `ModRegistryImpl`, `ModFolderManager`, `GameLocator`
   - เพิ่ม **`AndroidApkCompatibilityAnalyzer`** (คำสั่ง CLI `--check-apk <file.apk>`) และ **`MiniDewSessionLogger`** (`MiniDew-latest.txt` + `minidew-session.json`)
   - ชุดทดสอบ xUnit ผ่านทั้งหมด **14/14 Tests (0 warnings)**

---

## หมายเหตุทางเทคนิค (ความโปร่งใส)
- **MiniDew v1.0.0** ทำงานเป็นแอป Mod Loader แยกเต็มรูปแบบ (สแกน `manifest.json` รองรับ JSONC, ตรวจ PE `.dll` และ `content.json`, จัดลำดับ SemVer/Dependency แบบ Topological, ตรวจสุขภาพ APK 16KB, บันทึก `MiniDew-latest.txt`, และเปิดเกม `com.chucklefish.stardewvalley`)
- การรันม็อด C# `.dll` ที่คอมไพล์ผูกกับ `StardewModdingAPI.dll` ให้แทรกโค้ดสดเข้าไปในลูปเกม `.NET 9 / MonoGame` ของ `StardewValley.dll` ต้องอาศัยโฮสต์ฝั่ง `.NET 9 for Android` (`net9.0-android`) + `Mono.Cecil` IL-rewriter ซึ่งจะพัฒนาต่อในเฟสถัดไปบนเอนจิน `MinimalModLoader` นี้

---

## โครงสร้างโปรเจกต์

```text
DewM/
├── android/
│   ├── app/          # DewM v2.1.0 (com.nomedesu.dewm) — Mod Browser, Mod Manager, MiniDew Builder, 16KB Inspector
│   └── minidew/      # MiniDew v1.0.0 (com.nomedesu.minidew) — แอป Mod Loader ไอคอนไก่สีดำมิ้น + PC-style Console
├── src/
│   ├── MinimalModLoader.Abstractions/
│   ├── MinimalModLoader.Core/        # ModLoader v2.1.0, ModFolderManager, MiniDewSessionLogger, AndroidApkCompatibilityAnalyzer
│   ├── MinimalModLoader.GameHost/
│   └── MinimalModLoader.Runner/      # CLI (--check-apk, --install-mod, --list-mods, --locate-only)
├── samples/
├── tests/MinimalModLoader.Tests/     # xUnit 14/14 Passing
└── MinimalModLoader.sln
```

---

## การกำหนดเวอร์ชัน (Versioning Policy)
- อัปเดตเวอร์ชันเพิ่มทีละ `+0.1` ต่อการปล่อยอัปเดต (เช่น `v2.0.0` → `v2.1.0` → `v2.2.0`)

---

## วิธี Build จากซอร์สโค้ด

```bash
# 1) Build & Test MinimalModLoader v2.1.0 (.NET 8)
dotnet test MinimalModLoader.sln
dotnet run --project src/MinimalModLoader.Runner -- --check-apk path/to/game.apk

# 2) Build MiniDew v1.0.0 & DewM v2.1.0 (Android)
cd android
./gradlew :minidew:assembleRelease :app:assembleRelease
```
