# AGENTS.md — KernelSight (kısa reçete)

Bu klasör **kendi git reposudur** (`origin` = `github.com/husoelrey/kernelsight`, public, dal `main`). `Desktop\realme-root\AGENTS.md` içindeki kırmızı çizgiler aynen geçerli: telefonda `/system`, `/vendor`, disk bölümlerine yazma yok; `reboot`/Soft Reboot için onay al. Uygulama root (KernelSU `su`) ile çalışır, sistem dosyası değiştirmez.

## Build
```powershell
# Gerekirse eBPF motorlarını yeniden derle (Android NDK 30.0.14904198, yol build_*.py içinde)
python ebpf-engine\build_ebpf.py
python ebpf-engine\build_guard.py
python ebpf-engine\build_limiter.py
# Betikler çıktıyı kopyalamaz; değişen motoru APK'nın kullandığı yere sen kopyala:
Copy-Item ebpf-engine\librmx_ebpf_monitor.so app\src\main\jniLibs\arm64-v8a\ -Force
# APK: JDK 21 gerekir (kurulu: C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot).
# Sistemdeki varsayılan `java` 1.8 olduğu için önce JAVA_HOME'u ayarla; tools\jdk-25 Ghidra içindir.
$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
.\gradlew.bat assembleRelease   # imzalı release APK (keystore.properties gerekir); geliştirme için assembleDebug
```
Çıktı: `app\build\outputs\apk\release\app-release.apk` (veya debug: `app-debug.apk`). `*.apk`, `*.jks`, `keystore.properties`, `*.o`, `*_obj.h`, `ebpf-engine/*.so` ve `local.properties` `.gitignore`'da; commit'leme. Keystore yedeği Obsidian vault'taki `KernelSight Release Keystore Yedeği` notunda kayıtlıdır (sürüm çıkarırken yerel dosya yoksa oradan geri yükle).

## Deploy (telefon)
```powershell
adb devices -l; adb shell "su -c id"      # root doğrula (uid=0)
adb install -r app\build\outputs\apk\debug\app-debug.apk
```
Paket: `dev.husoelrey.kernelsight`. Telefonda sorun olursa Guard kuralları `iptables`/`ip6tables` (`CONNMARK 0x7ff00000`) ve `ifb0` + `tc tbf` ile uygulanır; servisi durdurmak kuralları temizler.

## Tag / yayın
```powershell
git add -A; git commit -m "feat: ..."
git tag vX.Y                 # son etiket: v6.3
git push origin main --tags
# Her sürümde imzalı release APK'yı GitHub Release'e asset olarak yükle (kullanıcı kuralı):
Copy-Item app\build\outputs\apk\release\app-release.apk app\build\outputs\apk\release\KernelSight-vX.Y.apk
gh release create vX.Y app\build\outputs\apk\release\KernelSight-vX.Y.apk --title "KernelSight vX.Y" --notes "..."
```
Mesaj stili: `feat:` / `fix:` / `perf:`. Sürüm numarası değişince `app\build.gradle.kts` içindeki `versionName` ile README başlığını da güncelle.
