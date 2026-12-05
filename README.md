# DewM (by NomeDesu)

> **DewM — Android Stardew Valley Mod Companion, In-App Mod Browser & Cross-Platform C# Mod Loader Core (MinimalModLoader)**
> พัฒนาโดย **NomeDesu** | เวอร์ชันล่าสุด **v2.0.0**

![Android](https://img.shields.io/badge/Android-8.0%2B_(API_26%2B)-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7F52FF?logo=kotlin&logoColor=white)
![.NET](https://img.shields.io/badge/.NET-8.0-512BD4?logo=dotnet&logoColor=white)
![C#](https://img.shields.io/badge/C%23-12-239120?logo=csharp&logoColor=white)
![Release](https://img.shields.io/badge/Release-v2.0.0-brightgreen)

---

## จุดเด่นของ DewM v2.0.0

1. **เว็บเบราว์เซอร์โหลดม็อดในตัว (ไม่ต้องใช้ Nexus API Key แล้ว)**
   - เปิดหน้าเว็บ **Nexus Mods**, **ModDrop**, และ **SMAPI Mod Compatibility** ได้โดยตรงในแอป
   - ล็อกอินบัญชีของตัวเองได้ทันทีพร้อมบันทึกคุกกี้/เซสชันข้ามการเปิดแอป
   - ดักจับลิงก์ดาวน์โหลดไฟล์ `.zip` จากหน้าเว็บอัตโนมัติ (ส่งคุกกี้ล็อกอินของ WebView ไปด้วย) ตรวจสอบความปลอดภัย Zip-Slip และแตกไฟล์เข้าโฟลเดอร์ม็อดให้อัตโนมัติ

2. **ย้ายโฟลเดอร์เก็บและอ่านม็อดรองรับ Android 11–15 อย่างปกติ**
   - ย้ายโฟลเดอร์ม็อดหลักออกมาอยู่นอก `/Android/data` ไปไว้ที่ **`/storage/emulated/0/DewM/Mods`**
   - จัดการม็อดด้วย `java.io.File` โดยตรงผ่านสิทธิ์ **All Files Access** (เปิด/ปิดม็อดแบบเติม `.`, นำเข้า `.zip`, ลบม็อด, เช็ก Dependency / UniqueID ซ้ำ, เช็กอัปเดตผ่าน `smapi.io`, โปรไฟล์ม็อด, สำรองและกู้คืน)
   - รองรับปุ่ม **Export SMAPI Pack (.zip)** และ **Sync to SAF Folder** สำหรับส่งชุดม็อดไปใช้งานร่วมกับ **SMAPI Launcher** ได้สะดวก
   - รองรับสลับไปใช้ `/storage/emulated/0/StardewValley/Mods` หรือ SAF แบบกำหนดเองได้ตลอดเวลา

3. **DewM Mod Loader & ตัวติดตั้ง SMAPI Android**
   - ตรวจจับตัวเกม Stardew Valley (`com.chucklefish.stardewvalley`) แท้จากเครื่อง / พื้นที่เก็บข้อมูล / SAF โดย **ไม่ฝังหรือแจกจ่ายไฟล์เกม APK**
   - รองรับติดตั้ง **SMAPI Launcher APK** (`NRTnarathip/SMAPILoader`), **SMAPI Core ZIP** (`NRTnarathip/SMAPI-Android-1.6`), หรือเลือกไฟล์ **SMAPI APK ในเครื่อง** ติดตั้งได้ทันที
   - มีหน้าดูบันทึกการทำงาน **SMAPI Log Viewer** กรองสี `ERROR` / `WARN` / `ALERT`

4. **MinimalModLoader Core (C# / .NET 8)**
   - โมดูล Mod Loader ต้นแบบสถาปัตยกรรมแบบ Modular คล้าย SMAPI (`ModScanner`, `DependencyResolver`, `ModAssemblyLoadContext`, `AssetManager`, `ModEventBus`, `ModRegistryImpl` Collectible Dynamic Proxy, `GameLocator`)
   - รองรับ `manifest.json` แบบ SMAPI (`MinimumApiVersion`, `UpdateKeys`, คอมเมนต์ `//` และ `/* */`, trailing comma)
   - เพิ่ม **`ModFolderManager`**: ดีฟอลต์พาธ `/storage/emulated/0/DewM/Mods` บน Android 11+, คำสั่ง `--install-mod <zip>`, `--list-mods`, `--enable-mod`, `--disable-mod`

---

## ดาวน์โหลดแอป Android (APK)

ดาวน์โหลดไฟล์ติดตั้ง **`DewM-v2.0.0.apk`** ได้ที่หน้า [GitHub Releases](https://github.com/PondThiti/DewM/releases/latest)

### การตั้งค่าเริ่มต้นบน Android 11+ (รวมถึง Xiaomi / POCO HyperOS)
1. ติดตั้ง `DewM-v2.0.0.apk` (แพ็กเกจ `com.nomedesu.dewm`)
2. เปิดแอป → แท็บ **จัดการม็อด** → กด **อนุญาตเข้าถึงไฟล์ทั้งหมด (All Files Access)** แอปจะสร้างโฟลเดอร์ `/storage/emulated/0/DewM/Mods` ให้อัตโนมัติ
3. ไปที่แท็บ **เว็บม็อด** → ล็อกอิน Nexus Mods ด้วยบัญชีของคุณเอง → กดดาวน์โหลดม็อด `.zip` → แอปจะดาวน์โหลดและแตกเข้า `DewM/Mods` ให้ทันที
4. หากใช้ **SMAPI Launcher (`abc.smapi.gameloader`)** สามารถกดปุ่ม **ส่งออกแพ็ก .zip ให้ SMAPI** หรือ **ซิงก์ไปโฟลเดอร์ SAF** เพื่อนำไปเปิดเล่นใน SMAPI Launcher ได้ทันที

---

## โครงสร้างโปรเจกต์ (Repository Structure)

```text
DewM/
├── android/                                 # แอป Android DewM (Kotlin + Jetpack Compose + Hilt + Room + WebView)
│   ├── app/src/main/java/com/stardewhub/app/
│   │   ├── core/apk/                        # GameDetector, ApkManifestInspector, SmapiPatcherEngine, ApkSignerHelper
│   │   ├── core/storage/                    # DirectModStorageHelper (Android 11+), SafStorageHelper, ZipExtractor, ShizukuHelper
│   │   ├── ui/store/                        # Embedded WebView Mod Browser (Nexus Mods / ModDrop / Auto-Download)
│   │   ├── ui/manager/                      # Mod Manager (Direct DewM/Mods + Profiles + Backup + SMAPI Pack Export)
│   │   ├── ui/smapi/                        # SMAPI Loader Installer (GitHub + Local APK) & Log Viewer
│   │   └── ui/settings/                     # Theme, Language (TH/EN), Mods Path, Browser Session, About DewM
├── src/                                     # MinimalModLoader C# (.NET 8) Core Engine
│   ├── MinimalModLoader.Abstractions/       # Public Mod API Contract + SMAPI-compatible Manifest
│   ├── MinimalModLoader.Core/               # Loader Engine, ModFolderManager, GameLocator
│   ├── MinimalModLoader.GameHost/           # Demo Game Host
│   └── MinimalModLoader.Runner/             # CLI Runner (--install-mod, --list-mods, --locate-only)
├── samples/                                 # Sample C# Mods & JSON Content Pack
├── tests/MinimalModLoader.Tests/            # xUnit Test Suite (12/12 Passing)
└── MinimalModLoader.sln
```

---

## วิธี Build จากซอร์สโค้ด

### 1. Android App (`android/`)
- ต้องใช้ **JDK 17** และ **Android SDK (compileSdk 35)**
```bash
cd android
./gradlew assembleRelease
```

### 2. MinimalModLoader Core (`.NET 8`)
```bash
# Build และรันชุดทดสอบ xUnit ทั้งหมด (12 Tests)
dotnet test MinimalModLoader.sln

# ติดตั้งม็อด .zip ลงโฟลเดอร์ Mods
dotnet run --project src/MinimalModLoader.Runner -- --install-mod path/to/mod.zip

# ดูรายการม็อดทั้งหมด
dotnet run --project src/MinimalModLoader.Runner -- --list-mods

# รันเดโม Mod Loader เต็มรูปแบบ
dotnet run --project src/MinimalModLoader.Runner
```

---

## บันทึกการเปลี่ยนแปลง (Changelog)

### v2.0.0 — Rebrand to **DewM** (by **NomeDesu**)
- เปลี่ยนชื่อแอปและรีโพซิทอรีเป็น **DewM** (`com.nomedesu.dewm`) พร้อมเครดิตผู้พัฒนา **NomeDesu**
- **เปลี่ยนหน้าโหลดม็อดเป็น WebView ในตัว** — ไม่ต้องขอ/ใส่ Nexus Mods API Key แล้ว ล็อกอินหน้าเว็บเองได้ตรงๆ พร้อมดักจับการดาวน์โหลด `.zip` และแตกเข้าโฟลเดอร์ม็อดอัตโนมัติ
- **ย้ายที่เก็บและอ่านม็อดสำหรับ Android 11+** — ใช้ `/storage/emulated/0/DewM/Mods` ผ่าน Direct File I/O (`All Files Access`) เป็นค่าเริ่มต้น พร้อมส่งออกแพ็ก `.zip` และซิงก์ไปโฟลเดอร์ SMAPI SAF
- **อัปเกรดตัวติดตั้ง SMAPI** — เพิ่มปุ่มสลับพรีเซ็ต `SMAPILoader` / `SMAPI-Android-1.6`, รองรับติดตั้ง SMAPI APK จากไฟล์ในเครื่อง และข้ามการก็อปปี้ตัวเกมซ้ำเมื่อติดตั้ง Standalone SMAPI Loader APK
- **อัปเกรด MinimalModLoader (C# / .NET 8)** — รองรับฟิลด์ `MinimumApiVersion` / `UpdateKeys`, เพิ่ม `ModFolderManager` (พาธ `/storage/emulated/0/DewM/Mods` บน Android 11+, ติดตั้ง `.zip` ป้องกัน Zip-Slip, เปิด/ปิดม็อด) และเพิ่มชุดทดสอบ xUnit เป็น 12/12 ผ่านทั้งหมด

### v1.2.0
- เพิ่มระบบค้นหาตัวเกม 3 ระดับ (Installed App / Storage Scan / SAF) และ Binary XML Manifest Inspector

### v1.0.0
- เปิดตัวโครงสร้าง MinimalModLoader C# (.NET 8) Core Engine และชุดทดสอบ xUnit 10 กรณี
