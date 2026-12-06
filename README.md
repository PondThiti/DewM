# DewM & MiniDew (by NomeDesu)

> **DewM v2.2.0 + MiniDew v2.2.0 — แอปจัดการม็อด Stardew Valley บน Android + ตัวรันม็อดจริงสไตล์ SMAPI Launcher บน .NET 9 Android**
> พัฒนาโดย **NomeDesu** | เวอร์ชันล่าสุด **DewM v2.2.0 / MiniDew v2.2.0 / MinimalModLoader v2.2.0**

![DewM](https://img.shields.io/badge/DewM-v2.2.0-2E7D32?labelColor=0E1316)
![MiniDew](https://img.shields.io/badge/MiniDew-v2.2.0_(Black_%26_Mint)-4FFFB0?labelColor=0E1316)
![Android](https://img.shields.io/badge/Android-9--16_(arm64)-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7F52FF?logo=kotlin&logoColor=white)
![.NET](https://img.shields.io/badge/.NET-9.0_Android-512BD4?logo=dotnet&logoColor=white)
![License](https://img.shields.io/badge/MiniDew_Runner-GPL--3.0-blue)

---

## โครงสร้างการทำงานแบบ 2 แอป (DewM + MiniDew)

1. **DewM (`com.nomedesu.dewm`) — แอปศูนย์รวมจัดการและดาวน์โหลดม็อด**
   - **เว็บเบราว์เซอร์โหลดม็อดในตัว (ไม่ต้องใช้ Nexus API Key)**: เปิด Nexus Mods / ModDrop ล็อกอินบัญชีตัวเอง ดักจับ `.zip` และแตกเข้าโฟลเดอร์ `/storage/emulated/0/DewM/Mods` อัตโนมัติ
   - **จัดการม็อดสำหรับ Android 11–16**: เปิด/ปิดม็อด, ตรวจ Dependency/UniqueID ซ้ำ, โปรไฟล์ม็อด, สำรองและกู้คืน
   - **ติดตั้ง MiniDew (ขั้นที่ 1)**: ติดตั้งแอป **MiniDew** (`com.nomedesu.minidew`) โลโก้ไก่ดำมิ้นได้จากใน DewM ทันที (ฝังไฟล์เซ็นชื่อ Release คีย์เดียวกับตัวแยก) พร้อมตัวตรวจสุขภาพ APK 16KB / POCO HyperOS
   - **โหลด SMAPI API จากเว็บ (ขั้นที่ 2)**: ดึงรายการ Release ล่าสุดของ **`NRTnarathip/SMAPI-Android-1.6`** ดาวน์โหลดไฟล์ `.zip` เก็บลง `/storage/emulated/0/DewM/SMAPI/` และส่งตรงเข้า **MiniDew** ให้อัตโนมัติ (หรือเลือกไฟล์ `.zip` จากเครื่อง)

2. **MiniDew (`com.nomedesu.minidew`) — แอปตัวรันม็อดสไตล์ SMAPI Launcher (`.NET 9 Android`)**
   - พัฒนาบนฐานโอเพ่นซอร์ส **GPL-3.0 `NRTnarathip/SMAPI-Android-Launcher`** ด้วย **.NET 9 for Android (`net9.0-android`)** + Custom Mono Runtime (`libmonosgen-2.0.so` 16KB aligned) + Harmony / MonoMod + AssemblyStore v2
   - **รันม็อดจริงในเกม Stardew Valley 1.6.15+**: โคลนและแพตช์แอสเซมบลีจากตัวเกมแท้ (`com.chucklefish.stardewvalley` / Samsung Galaxy Store) โหลด **SMAPI API (`.zip`)** และรันม็อด C# / Content Patcher สดในเกม
   - **เชื่อมต่อโฟลเดอร์ `/storage/emulated/0/DewM/Mods` โดยตรงบน Android 11+**: ใช้ Harmony Hook เปลี่ยนเส้นทาง `SMAPI SCore` ให้อ่านม็อดตรงจาก `/DewM/Mods` (เมื่ออนุญาต All Files Access) และซิงก์ไฟล์บันทึก `SMAPI-latest.txt` มายัง `/DewM/Logs/MiniDew-latest.txt` เพื่อให้ DewM เปิดดู Log ได้ทันที
   - **ดีไซน์โทนดำมิ้น + โลโก้ไก่สีดำมิ้น (Black & Mint Chicken)** พร้อมปุ่มลัดเปิดกลับไปยัง DewM และรับ Intent นำเข้า SMAPI `.zip` จาก DewM แบบ 1 คลิก

---

## การกำหนดเวอร์ชัน (Versioning Policy)
- อัปเดตเวอร์ชันเพิ่มทีละ `+0.1` ต่อการปล่อยอัปเดต (`v2.0.0` → `v2.1.0` → **`v2.2.0`**)

---

## โครงสร้างโปรเจกต์

```text
DewM/
├── android/
│   └── app/                  # DewM v2.2.0 (com.nomedesu.dewm) — Mod Browser, Mod Manager, MiniDew Installer, SMAPI Web Downloader
├── minidew-launcher/         # MiniDew v2.2.0 (com.nomedesu.minidew) — .NET 9 Android Mod Runner (GPL-3.0, based on SMAPI-Android-Launcher)
├── src/                      # MinimalModLoader Core v2.2.0 (.NET 8) + APK 16KB Compatibility Analyzer CLI
├── samples/
├── tests/MinimalModLoader.Tests/   # xUnit 14/14 Passing
└── MinimalModLoader.sln
```

---

## วิธี Build จากซอร์สโค้ด

```powershell
# 1) Build & Test MinimalModLoader v2.2.0 (.NET 8)
dotnet test MinimalModLoader.sln

# 2) Build MiniDew v2.2.0 (.NET 9 Android — ต้องติดตั้ง .NET 9 SDK + android workload + custom libmonosgen-2.0.so + DependenciesDll)
dotnet build minidew-launcher/Launcher/Launcher.csproj -c Release -p:_AndroidTargetingPackId=35 -p:_AndroidRuntimePackId=35

# 3) Build DewM v2.2.0 (Android)
cd android
./gradlew :app:assembleRelease
```

---

## ลิขสิทธิ์และเครดิตโอเพ่นซอร์ส (Credits & License)
- ตัวรันม็อด **MiniDew** (`minidew-launcher/`) พัฒนาต่อยอดจากโปรเจกต์โอเพ่นซอร์ส **[NRTnarathip/SMAPI-Android-Launcher](https://github.com/NRTnarathip/SMAPI-Android-Launcher)** ภายใต้สัญญาอนุญาต **GNU General Public License v3.0 (GPL-3.0)**
- รองรับ **SMAPI Android API** จาก **[NRTnarathip/SMAPI-Android-1.6](https://github.com/NRTnarathip/SMAPI-Android-1.6)** และ **[Pathoschild/SMAPI](https://github.com/Pathoschild/SMAPI)**
- ไม่มีการแจกจ่ายหรือฝังไฟล์ตัวเกม Stardew Valley แต่อย่างใด ผู้ใช้ต้องติดตั้งตัวเกมแท้จาก Google Play Store หรือ Samsung Galaxy Store
