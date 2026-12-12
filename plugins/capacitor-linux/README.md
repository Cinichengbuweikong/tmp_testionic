# capacitor-linux

鍦?Capacitor App 閲岃窇涓€涓?*鐪熸鐨?Linux 鐜**锛堢绾裤€侀殢 App 鍒嗗彂锛夛紝骞舵彁渚涳細

- **娴佸紡缁堢**锛歚write()` / `sendKey()` + `consoleOutput` 浜嬩欢锛屽彲浠ヤ氦浜掕窇 `vi`銆乣node`銆丷EPL锛?
- **鍛戒护鎵ц**锛歚exec({command})` 鎷垮埌閫€鍑虹爜 / stdout / stderr锛圓ndroid 璧?9p 鏂囦欢閫氶亾锛屼笌 tty 瑙ｈ€︼級锛?
- **鏂囦欢鍏变韩**锛氬涓荤洰褰?鈫?瀹㈡埛鏈?`/mnt/host`锛堝弻鍚戝疄鏃讹級锛?
- **绔彛杞彂**锛氭妸瀹㈡埛鏈洪噷鐨?TCP 鏈嶅姟鏄犲皠鍒板涓?`127.0.0.1`锛?
- **鍜屽師鐢熶簰閫?*锛氬鏈?鈫?App 鍘熺敓浠ｇ爜鐨勫弻鍚?TCP锛堟櫘閫?Socket锛?*涓嶉渶瑕佹柊鎻掍欢 API**锛岃 [12](#12-涓庡師鐢熶唬鐮佷簰鐩搁€氫俊)锛夛紱
- **鍖呯鐞?*锛氬鎴锋満鑷甫 Alpine 鐨?`apk`锛屽彲鎹㈠浗鍐呴暅鍍忥紙`setApkMirror`锛夛紱
- **鎸佷箙鍖?*锛欰ndroid `rootfsMode:'disk'` 鏁寸洏鎸佷箙锛坄apk add` 淇濈暀锛夛紱iOS realfs 澶╃劧鎸佷箙銆?

| 骞冲彴 | 寮曟搸 | 闅旂 | 鐘舵€?|
|---|---|---|---|
| Android | QEMU TCG锛?*鐙珛杩涚▼**锛?| `process`锛氬鎴锋満宕╂簝/panic 涓嶆嫋鍨?App | 鉁?arm64 鐪熸満瀹炴祴锛圥ixel/Redmi锛?|
| iOS | iSH-ARM64锛?*App 杩涚▼鍐?*锛屾潵鑷?[OpenMinis/ish-arm64](https://github.com/OpenMinis/ish-arm64)锛孫penMinis 鏄竴涓凡涓婄嚎鐨?宸叉湁涓囩骇鐢ㄦ埛鐨?Agent 杞欢 鍏跺唴閮ㄥ氨浣跨敤杩欎釜寮曟搸浠ュ湪 iOS 涓婂惎鍔?Linux https://zhuanlan.zhihu.com/p/2045570157783807562锛?| `none`锛歩SH/鍐呮牳绾у穿婧冧細甯﹁蛋 App | 鉁?妯℃嫙鍣ㄥ疄娴嬶紙CI 姣忔璺戯級锛涚湡鏈烘湭鍥炲綊 |
| Web | 鏃?| 鈥?| 鉂?`UNSUPPORTED_PLATFORM` |

- Android锛欰lpine **3.25.0**锛坅pk-tools 3.0.11 / BusyBox 1.38锛? kernel **7.3.8-0-virt** /
  QEMU **1:11.1.4**锛屽彧鏀寔 `arm64-v8a`锛屾渶浣?**Android 7.0锛圓PI 24锛?*锛?
  杩愯鏃讹紙kernel/rootfs/QEMU锛?*鏋勫缓鏈熺敓鎴愩€佷笉鍏ュ簱**銆?
- iOS锛欰lpine minirootfs **3.25.0**锛堣剼鏈敓鎴愮殑 rootfs锛屽惈 `/init`/`/etc/capinux`锛夛紝鏈€浣?
  **iOS 15**锛涘鎴锋満 `/` = 瀹夸富 `<App 瀹瑰櫒>/Documents/linuxvm/ish-root`锛坮ealfs锛夛紱
  寮曟搸涓?rootfs **宸插叆搴?*锛坄ios/CapISH.xcframework`锛孏PLv3锛岃 `ios/PREBUILT.md`锛夈€?
- **iOS 鏃犻渶缂栬瘧 iSH**锛氫粨搴撳凡甯?CI 鏋勫缓鐨?`CapISH.xcframework` + 澶存枃浠讹紙iSH `c5c264d`锛?
  2026-12-12 鍒锋柊锛孹code 16.4锛夛紱clone 鍚?`npx cap sync ios` + Xcode 鐩存帴鏋勫缓銆?
- **瀹屽叏绂荤嚎**锛歬ernel / rootfs / 寮曟搸閮介殢 App 鍒嗗彂锛岄娆″惎鍔ㄤ笉闇€瑕佺綉缁溿€?

### 2026-12 鍙樻洿锛氬師鐢熷彧鍙戝師濮嬪瓧鑺傦紝杩囨护浜ょ粰 `capacitor-linux/utils`

浠ュ墠 Android/iOS 鍘熺敓渚т細鐩存帴鎶?`ESC[31m`銆乣ESC[2J` 涔嬬被鐨勬帶鍒跺瓧绗﹀墺鎺夊啀鍙戠粰 JS銆傞棶棰樻槸锛?

- 杩囨护鍚?*淇℃伅灏辨病浜?*锛宍vi` / `top` 杩欑被鍏ㄥ睆绋嬪簭鏃犳硶浣跨敤锛屽竷灞€涔熶細閿欎贡锛?
- "鏄惁杩囨护"鏈鐢辫皟鐢ㄦ柟鍐冲畾锛堢函鏂囨湰闈㈡澘瑕佽繃婊わ紝缁堢瑕佸師濮嬶級锛屾彃浠朵笉璇ユ浛鐢ㄦ埛鍋氬喅瀹氥€?

鐜板湪锛?

- 鍘熺敓**鍙師鏍锋惉杩愬瓧鑺?*锛歚consoleOutput` 浜嬩欢鍜?`exec()` 鐨?stdout/stderr 閮戒繚鐣欐帶鍒跺簭鍒楋紱
- 娌℃湁浠讳綍 `ansiStrip:true` / `consoleOutputRaw` / `setAnsiStrip` 涔嬬被鐨?*寮€鍏?*鈥斺€?
  **榛樿灏辨槸鍘熷杈撳嚭**锛?
- 瑕佺函鏂囨湰鏃讹紝浠庣嫭绔嬪瓙璺緞寮曞叆宸ュ叿鍑芥暟鑷繁杩囨护锛堜笉渚濊禆 Capacitor銆佷笉瑙﹀彂鍘熺敓锛夛細

  ```ts
  import { Linux } from 'capacitor-linux';
  import { ansiStrip, AnsiStreamFilter } from 'capacitor-linux/utils';

  // 涓€娆℃€э細閫傚悎 exec() 鐨勫畬鏁磋緭鍑?
  const r = await Linux.exec({ command: 'printf "\033[31mred\033[0m\n"' });
  console.log(r.stdout);            // "\u001b[31mred\u001b[0m\n"
  console.log(ansiStrip(r.stdout)); // "red\n"

  // 娴佸紡锛氶€傚悎 consoleOutput锛堣法 chunk 鐨?ESC 搴忓垪涓嶄細婕忓崐鎴級
  const filter = new AnsiStreamFilter();
  await Linux.addListener('consoleOutput', (ev) => {
    appendPlainText(filter.feed(ev.data));
  });
  ```

- 缁堢娓叉煋鐩存帴鐢ㄥ師濮嬭緭鍑猴紱閰嶅鎻掍欢 [`capacitor-xterm`](../capacitor-xterm/README.md)
  鐨?`term.connect({ output })` 鍙互鐩存帴鎺?`consoleOutput`锛宍vi`/棰滆壊/娓呭睆閮借兘姝ｇ‘娓叉煋銆?

> 鏈粨搴撶ず渚嬶細`TerminalPlayground.vue` 鐢?*鍘熷杈撳嚭 + xterm**锛堜笉璋冪敤 ansiStrip锛夛紱
> `PluginTestView.vue` 鐨?Linux 鎺㈤拡鐢?`ansiStrip` 鎶婅緭鍑鸿浆鎴愮函鏂囨湰鍋氭柇瑷€銆?

### 鏈枃瀵艰埅

| 鎯崇煡閬撲粈涔?| 鐪嬪摢閲?|
|---|---|
| 浠?0 鎺ュ叆锛堣鎻掍欢 鈫?鐢熸垚杩愯鏃?鈫?鏈€灏忕ず渚嬶級 | [1.0 checklist](#10-浠?0-寮€濮嬮厤缃甤hecklist) |
| 鏋舵瀯涓庢暟鎹祦锛圦EMU / iSH / 閫氶亾 / 绾跨▼妯″瀷锛?| [2. 鏋舵瀯](#2-鏋舵瀯) |
| 姣忎釜 API 鐨勭湡瀹炶涓恒€侀檺鍒躲€佸钩鍙板樊寮?| [3. API](#3-api) |
| Android 鍐呴儴瀹炵幇缁嗚妭锛坋xec 閫氶亾銆佺鐩樸€佺綉缁溿€佸璁¤褰曪級 | [4. Android 缁嗚妭](#4-android-缁嗚妭) |
| iOS 鍐呴儴瀹炵幇缁嗚妭 | [5. iOS 缁嗚妭](#5-ios-缁嗚妭) |
| 娴嬭瘯 / 鍥炲綊 / 鎺㈤拡 | [7. 娴嬭瘯涓庡洖褰抅(#7-娴嬭瘯涓庡洖褰? |
| 鎺掗敊 | [9. 鎺掗敊](#9-鎺掗敊) |
| **浠ｇ爜瀵艰锛堟枃浠惰亴璐ｃ€佹敼鍝噷锛?* | [10. 缁存姢鍦板浘](#10-缁存姢鍦板浘) |
| **鍗囩骇 Alpine / QEMU / iSH** | [11. 鍗囩骇 Linux / QEMU / iSH](#11-鍗囩骇-linux--qemu--ish) |
| **鍜屽師鐢熶唬鐮佸弻鍚戦€氫俊锛圱CP锛屾棤闇€鏂?API锛?* | [12. 涓庡師鐢熶唬鐮佷簰鐩搁€氫俊](#12-涓庡師鐢熶唬鐮佷簰鐩搁€氫俊) |

---

## 1. 瀹夎涓庢瀯寤?

### 1.0 浠?0 寮€濮嬮厤缃紙checklist锛?

涓嬮潰鍋囪浣犲凡缁忔湁涓€涓?**Capacitor 8** 鐨?App锛圴ue/React/鍘熺敓澹抽兘琛岋級锛屽苟涓旇鍦ㄩ噷闈㈠姞
Linux 鑳藉姏銆傛寜椤哄簭鍋氾紝姣忎竴姝ラ兘鏈夐獙鏀舵爣鍑嗐€?

#### 姝ラ 0锛氱幆澧?

| 瑕佸仛鐨勪簨 | 闇€瑕佺殑鐜 |
|---|---|
| 鍙啓 JS / 璺?Android | Node 22+銆乶pm銆丄ndroid Studio/SDK銆丣DK 21銆乤rm64 鐪熸満鎴栨ā鎷熷櫒 |
| 璺?iOS | **macOS** + Xcode 26锛堟垨鍏煎鐗堟湰锛夈€乮OS 15+ 妯℃嫙鍣?鐪熸満 |
| 鏋勫缓 Android 杩愯鏃?| Python 3.10+銆佺綉缁滐紙涓嬭浇 Alpine/QEMU锛涗笅杞界害 85MB锛岃惤鐩樼害 150MB锛?|
| iOS 寮曟搸 | **浠撳簱宸插甫棰勭紪璇戝紩鎿?rootfs**锛宑lone 鍚庣洿鎺?`npx cap sync ios`锛涘彧鏈夊崌绾?鏀瑰紩鎿庢墠闇€瑕?macOS 閲嶅缓锛堣 [ISH-IOS.md](ISH-IOS.md)銆乕ios/PREBUILT.md](ios/PREBUILT.md)锛?|

> 鍏ュ簱鎯呭喌涓嶅悓锛?*iOS 寮曟搸涓?rootfs 宸插叆搴?*锛坄ios/CapISH.xcframework`銆?
> `ios/Sources/LinuxPlugin/Resources/rootfs.tar`锛夛紝clone 鍚?`npx cap sync ios` 鍗冲彲鐢紱
> **Android 杩愯鏃讹紙kernel/rootfs/QEMU锛変笉鍏ュ簱**锛屽共鍑€ clone 蹇呴』鍏堣窇
> `python3 scripts/fetch-linux-runtime.py`锛屽惁鍒欐彃浠惰兘缂栬瘧浣?
> `getCapabilities().supported === false`锛堥敊璇俊鎭細鎻愮ず `ENGINE_MISSING`锛夈€?

#### 姝ラ 1锛氭妸鎻掍欢瑁呰繘瀹夸富 App

```bash
# 浠撳簱鍐呭紑鍙戯細鏍圭洰褰曞凡缁忕敤 file: 渚濊禆寮曠敤浜嗘彃浠?
npm install
npm run build          # prebuild 浼氬厛 build:plugins锛堢敓鎴愬悇鎻掍欢 dist/锛?

# 濡傛灉浣犲湪鑷繁鐨?App 閲岀敤锛?
npm install ./plugins/capacitor-linux
npx cap sync
```

楠屾敹锛歚npx cap sync` 鐨勮緭鍑洪噷鍑虹幇 `capacitor-linux`銆傦紙鏈粨搴撴牴鐩綍寮曠敤浜?21 涓湰鍦版彃浠讹紝
浣犵殑 App 鏁伴噺鍙兘涓嶅悓锛沗npx cap sync ios` 浼氭墦鍗拌瘑鍒埌鐨勬彃浠舵暟銆傦級

#### 姝ラ 2锛氱敓鎴?Android 杩愯鏃?

```bash
cd plugins/capacitor-linux
python3 scripts/fetch-linux-runtime.py
```

浜х墿鍦?`plugins/capacitor-linux/runtime/android/`锛坓itignore锛夛細

- `assets/linux/{kernel,rootfs.cpio,rootfs.tar,manifest.json}`
  锛?*娉ㄦ剰鏂囦欢鍚嶆病鏈?`.gz`**锛欰GP/AAPT 浼氭妸 assets 閲屼互 `.gz` 缁撳熬鐨勬枃浠舵敼鍚嶏紝鎵€浠ユ瀯寤鸿剼鏈?
  鐩存帴鍙?`rootfs.cpio`锛屽唴瀹逛粛鏄?gzip锛屽唴鏍告寜 magic 瀛楄妭璇嗗埆锛?
- `jniLibs/arm64-v8a/libqemu-system-aarch64.so` + 渚濊禆搴?

鐒跺悗蹇呴』璁╁涓?App 鍏佽 QEMU 鍘熺敓搴撹瑙ｅ帇鎵ц锛圕apacitor 8 / AGP 榛樿鍙兘涓嶈В鍘嬶級锛?

```gradle
// android/app/build.gradle
android {
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}
```

鍚屾椂纭 `minSdk >= 24`銆乣abiFilters` 鍖呭惈 `arm64-v8a`銆?

楠屾敹锛歚npx cap sync android` 鍚?APK 閲岃兘鐪嬪埌 `lib/arm64-v8a/libqemu-system-aarch64.so`锛?
`Linux.getCapabilities()` 杩斿洖 `supported:true, engine:'qemu-tcg'`銆?

#### 姝ラ 3锛氱敓鎴?iOS 杩愯鏃?

```bash
# 1) 浠撳簱宸叉彁浜ら缂栬瘧 ios/CapISH.xcframework + ios/ish-headers + rootfs.tar锛?
#    clone 鍚庝笉闇€瑕佺紪璇?iSH锛岀洿鎺ョ敓鎴?SPM 娓呭崟銆?
#    浜х墿鏉ユ簮/鏍￠獙鍜?閲嶅缓鏂瑰紡锛歩os/PREBUILT.md銆両SH-IOS.md
npx cap sync ios

# 2) 濡傛灉鐢ㄤ簡 capacitor-python锛屼粛瑕佺敓鎴?Python iOS 杩愯鏃?
node plugins/capacitor-python/scripts/fetch-python-ios-runtime.mjs
```

瀹夸富 App 鐨勬灦鏋勫繀椤昏 `ARCHS=arm64` 涓?`EXCLUDED_ARCHS=x86_64`锛坕SH-ARM64 娌℃湁 x86_64 鍒囩墖锛夛細

```bash
xcodebuild -project ios/App/App.xcodeproj -scheme App \
  -destination 'platform=iOS Simulator,name=iPhone 17' \
  ARCHS=arm64 ONLY_ACTIVE_ARCH=NO EXCLUDED_ARCHS=x86_64 \
  -derivedDataPath build/ios CODE_SIGNING_ALLOWED=NO build
```

楠屾敹锛欰pp 鍚姩鍚?`Linux.getCapabilities()` 杩斿洖 `supported:true, engine:'ish-arm64'`锛?
`start()` 鎴愬姛锛宍getStatus().running === true`銆?

#### 姝ラ 4锛氭渶灏忓彲鐢?JS

```ts
import { Linux } from 'capacitor-linux';

const caps = await Linux.getCapabilities();
if (!caps.supported) throw new Error(caps.reasons.join('; '));

const consoleOut = await Linux.addListener('consoleOutput', (e) => {
  console.log(e.stream, e.data);
});

await Linux.start({ bootTimeoutMs: 180000 });   // iOS 棣栨瑙ｅ寘 rootfs
const r = await Linux.exec({ command: 'uname -a; cat /etc/alpine-release' });
console.log(r.code, r.stdout, r.stderr);

const share = await Linux.getShareDir();
console.log(share.hostPath, share.guestPath);   // 瀹夸富鐩綍 <-> /mnt/host

await Linux.stop();
await consoleOut.remove();
```

楠屾敹锛歚r.code === 0`锛宻tdout 閲屾湁 `aarch64` 鍜?Alpine 鐗堟湰锛沗share.hostPath` 瀛樺湪銆?

#### 姝ラ 5锛氭寜闇€缁х画

- 浜や簰寮忕粓绔細`write()` / `sendKey()` + `consoleOutput`锛?
- 鏂囦欢浜ゆ崲锛氬線 `share.hostPath` 鍐欙紝瀹㈡埛鏈?`/mnt/host` 璇伙紱
- 鎸佷箙鍖栵細Android 鐢?`start({ rootfsMode: 'disk' })`锛堟暣鐩?ext4锛夛紱iOS 澶╃劧鎸佷箙锛坮ealfs锛夛紱
- 鐘舵€侊細`vmState` 浜嬩欢锛堜袱绔兘鏀寔锛夋垨杞 `getStatus()`锛?
- 鎵撳寘/绛惧悕锛歩OS 寮曟搸鏄?GPLv3锛屽晢鐢ㄥ墠鐪?[ISH-IOS.md](ISH-IOS.md) 鐨勮鍙瘉璇存槑銆?

### 1.1 瀹夸富 App

```bash
npm install
npm run build:plugins          # 鏋勫缓 plugins/*/dist锛堜笉鍏ュ簱锛?
npx cap sync
```

`npm run build` 浼氶€氳繃 `prebuild` 鑷姩璺?`build:plugins`锛涘共鍑€ clone 涓嶉渶瑕侀澶栨楠ゃ€?

### 1.2 Android 杩愯鏃?

```bash
cd plugins/capacitor-linux
python3 scripts/fetch-linux-runtime.py     # 涓嬭浇 Alpine/QEMU锛岀敓鎴?runtime/锛堜笉鍏ュ簱锛?
```

鏋勫缓 APK 鏃跺繀椤诲厑璁?native 搴撹В鍘嬶紙QEMU 瀛愯繘绋嬭浠?`nativeLibraryDir` 鎵ц锛夛細

```gradle
android.packaging.jniLibs.useLegacyPackaging = true
```

### 1.3 iOS 杩愯鏃?

```bash
# 1) 浠撳簱宸插甫棰勭紪璇戝紩鎿庯紙ios/CapISH.xcframework锛夊拰 rootfs.tar锛岀洿鎺?sync锛?
npx cap sync ios

# 2) 濡傛灉鐢ㄤ簡 capacitor-python锛?
node plugins/capacitor-python/scripts/fetch-python-ios-runtime.mjs

# 3) 鍙湁鍗囩骇 iSH / 鏀?scripts/vm/*.c / 鏀硅ˉ涓?/ 鎹?rootfs 鎵嶉噸寤猴細
#    bash plugins/capacitor-linux/scripts/fetch-ish-ios-runtime.sh
#    瀹屾暣璇存槑锛欼SH-IOS.md锛涗骇鐗╂潵婧?鏍￠獙鍜岋細ios/PREBUILT.md
```

> `npx cap copy ios` 涓嶄細鐢熸垚 `packageClassList`锛屼細瀵艰嚧鎵€鏈夋彃浠舵姤
> `plugin is not implemented on ios`銆傛敼瀹屾彃浠?渚濊禆鍚庤鐢?`npx cap sync ios`銆?

---

## 2. 鏋舵瀯

### Android锛圦EMU锛?

```
WebView/JS 鈹€鈹€Capacitor鈹€鈹€> LinuxPlugin.java 鈹€鈹€> LinuxVm.java
                                              鈹溾攢 QEMU 瀛愯繘绋嬶紙TCG锛岀嫭绔嬭繘绋嬶級
                                              鈹?   鈹溾攢 virtio-blk  disk.img锛坉isk 妯″紡锛?
                                              鈹?   鈹溾攢 virtio-9p    hostPath 鈫?/mnt/host
                                              鈹?   鈹斺攢 chardev socket: ttyAMA0 / ttyAMA1
                                              鈹斺攢 鎻愬彇 assets/linux/{kernel,rootfs} 鍒?files/linuxvm
```

- `rootfsMode:'ram'`锛歳ootfs 瑙ｈ繘鍐呭瓨锛屽惎鍔ㄥ揩銆侀噸鍚繕鍘燂紱
- `rootfsMode:'disk'`锛氭暣鐩?ext4 钀藉埌 `disk.img`锛宍apk add` 鍜?`/root` 鎸佷箙锛?
- kernel panic 鍙 QEMU锛孉pp 鏀跺埌 `vmExited` 鍚庡彲浠ラ噸鏂?`start()`銆?

### iOS锛坕SH-ARM64锛岃繘绋嬪唴锛?

```
WebView/JS 鈹€鈹€Capacitor鈹€鈹€> LinuxPlugin.swift 鈹€鈹€> CapISHBridge (C)
                                                鈹溾攢 capish-boot-ios.c   涓€娆℃€?boot
                                                鈹溾攢 capish-shell-ios.c  PTY + /bin/sh -i
                                                鈹斺攢 capish-rootfs-ios.c 瑙ｅ寘 rootfs.tar
```

- **realfs**锛氬鎴锋満 `/` = `<Documents>/linuxvm/ish-root`锛屾病鏈?`disk.img`锛?
- **PTY**锛歚pty_open_fake()` 閫?`/dev/pts/N`锛屽父椹?`/bin/sh -i`锛沗write()`/`sendKey()`
  灏辨槸寰€杩欎釜 PTY 鍐欏瓧鑺傦紝`consoleOutput` 鏄畠鐨勮緭鍑猴紱
- **exec**锛氬湪鍚屼竴涓?shell 閲屾墽琛屼竴鏉″懡浠わ紝鐢?`\x1fB<id>\x1f` / `\x1fE<id>:code\x1f`
  鏍囪鍒囧嚭 stdout/exit code锛?
- **鍏变韩鐩綍**锛歚<Documents>/linuxvm/share` 鍦?boot 鏃?`do_mount(&realfs, ...)` 鍒?
  `/mnt/host`锛屽弻鍚戝疄鏃讹紱
- **boot 鏄竴娆℃€х殑**锛歚mount_root`/`become_first_process` 涓嶈兘鍦ㄥ悓涓€涓繘绋嬮噷鍋氱浜屾銆?
  鍥犳 stop/restart 鍙噸鍚?shell锛涙崲 rootfs銆乣reset({deleteRootfs:true})` 闇€瑕侀噸鍚?App銆?

---

## 3. API

鎵€鏈夋柟娉曡繑鍥?Promise銆備簨浠剁敤 `addListener`銆?

### 3.1 `getCapabilities()`

```ts
const caps = await Linux.getCapabilities();
// Android: engine 'qemu-tcg', isolation 'process'
// iOS:     engine 'ish-arm64', isolation 'none'
```

鍏抽敭瀛楁锛歚supported`銆乣engine`銆乣architecture`銆乣nativeExecution`銆乣isolation`銆?
`apkAvailable`銆乣persistence`銆乣minimum`銆乣reasons`銆?

### 3.2 `start(options?)` 鈫?`LinuxStatus`

| 鍙傛暟 | Android | iOS | 璇存槑 |
|---|---|---|---|
| `bootTimeoutMs` | 鉁?| 鉁?| 榛樿 180000/120000锛涜秴鏃?reject |
| `kernelCmdline` | 鉁?| 鉂?蹇界暐 | 杩藉姞鍐呮牳鍛戒护琛岋紙璋冭瘯鐢級 |
| `rootfsArchivePath` | 鈥?| 鉁?| iOS 棣栨瑙ｅ寘鏉ユ簮锛涘凡 boot 鍚庢崲璺緞浼氳鎷?|
| `memoryMb`/`cpus`/`rootfsMode`/`diskSizeMb`/`forwardPorts` | 鉁?| 鉂?蹇界暐 | iSH 鍥哄畾閰嶇疆 |

iOS 棣栨鍚姩浼氳嚜鍔ㄨВ鍖?rootfs锛涚浜屾鍚姩澶嶇敤 `ish-root`銆傚凡 boot 鍚?*涓嶈鍐嶆崲 rootfs**銆?

#### iOS 鐨?`rootfsMode`

iOS 鏄?*杩涚▼鍐?*妯℃嫙锛坕SH realfs锛夛細瀹㈡埛鏈?`/` 灏辨槸 App `Documents/linuxvm/ish-root/` 杩欎釜瀹夸富鐩綍锛?
娌℃湁鐙珛鐨勭鐩橀暅鍍忥紝鎵€浠ワ細

- `start({ rootfsMode: 'ram' })` 涓?`start({ rootfsMode: 'disk' })` **閮借兘姝ｅ父鍚姩**锛?
  浣?`status.rootfsMode` 鎭掍负 `"disk"`銆乣persistence` 鎭掍负 `"disk"`锛堟暟鎹湰鏉ュ氨鍦ㄥ涓绘枃浠剁郴缁熼噷锛岄噸鍚?App 涔熷湪锛夛紱
- 鎯宠"姣忔鍏ㄦ柊"鐨勬晥鏋滅敤 `reset({ deleteRootfs: true })`锛堥渶鍦?App 閲嶅惎鍚庢墽琛岋紝瑙?3.8锛夛紱
- `diskSizeMb` / `memoryMb` / `cpus` 鍦?iOS 涓婅蹇界暐銆?

> CI 浼氬垎鍒敤 `ram` / `disk` 涓ょ鍙傛暟鍚勫惎鍔ㄤ竴娆″苟璺?`exec`锛岀‘璁や袱绉嶅叆鍙傞兘涓嶆姤閿?
> 锛坄.github/workflows/ios.yml`锛岀粨鏋滈噷 `linuxIos.modes`锛夈€?

### 3.3 `stop()` / `restart()`

- Android锛歚stop()` 鍏?`poweroff`锛? 绉掍笉閫€鍐嶆潃锛沗restart()` 閲嶅惎 VM 杩涚▼銆?
- iOS锛氬彧鏉€/閲嶅惎瀹㈡埛鏈?shell锛宐oot 鐘舵€佷繚鐣欙紱`stop()` 鍚庡彲浠ュ啀娆?`start()` 鎷夋柊 shell銆?
- iOS 鍚姩杩囩▼涓皟鐢?`stop()` 浼氳繑鍥?`BUSY_STARTING`锛坆oot 鏄笉鍙彇娑堢殑杩涚▼绾у垵濮嬪寲锛夈€?

### 3.4 `write({ data, encoding? })`

寰€瀹㈡埛鏈?stdin 鍐欏瓧鑺傘€?

- `encoding: 'utf8' | 'base64'`锛堥粯璁?utf8锛夛紱
- 澶ф鍐欏叆浼氬惊鐜啓瀹岋紙鏈€澶氱瓑 0.5s锛夛紝澶辫触杩斿洖 `WRITE_PARTIAL`锛?
- 杩欏氨鏄敭鐩樿緭鍏ワ細`write({data:'ls\n'})`銆佺粰 `read`/REPL 鍠傛暟鎹€?
- **杩欐槸鏈€蹇€佷篃鏄渶甯哥敤鐨勬墽琛屾柟寮?*锛堢湡鏈哄疄娴?`echo` 寰€杩?15鈥?6ms銆乣ls` 225ms锛夛紱
  涓?`exec()` 鐨勫欢杩熷樊寮傚拰鍘熷洜瑙?[3.5 鏈熬](#寤惰繜write缁堢vs-execapi--鍔″繀鍒嗘竻)銆?

#### 澶ф鍐欏叆锛堢矘璐磋剼鏈?/ 鐏屾暟鎹級涓?`WRITE_PARTIAL`

鎺у埗鍙?socket 鍐欐槸**闃诲**鐨勶細瀹㈡埛鏈轰笉娑堣垂鏃讹紙鍓嶅彴璺戠潃闀垮懡浠ゃ€佹垨涓€娆¤创浜嗗緢澶т竴娈碉級锛?
鍐欎細鍗′綇銆備袱绔兘鍋氫簡鏈夌晫澶勭悊锛?

| 骞冲彴 | 琛屼负 |
|---|---|
| Android | 鍐欏叆鏀惧埌**涓撶敤鍐欑嚎绋?*锛宍write()` 鏈€澶氱瓑 **5s**銆乣sendKey()` 姣忔鏈€澶?**2s**锛涜秴鏃?reject `WRITE_PARTIAL`锛?*鏁版嵁浠嶅湪鍚庡彴缁х画鍐?*锛堜笉涓級 |
| iOS | C 灞傚惊鐜啓锛屽鎴锋満涓嶆秷璐规椂鏈€澶氱瓑 **~0.5s**锛岃繑鍥炲凡鍐欏瓧鑺傛暟 鈫?reject `WRITE_PARTIAL`锛?*鍓╀綑閮ㄥ垎涓㈠純**锛堥渶瑕侀噸鍙戯級 |

瀹炴祴锛圓ndroid 鐪熸満锛? MiB 鐏岃繘涓嶈鎺у埗鍙扮殑瀹㈡埛鏈猴級锛?
`{"ok":false,"err":"WRITE_PARTIAL鈥?,"ms":5095}` 鈥斺€?5.1s 杩斿洖锛屼笉鍐嶆妸 ioWorker 鍗℃锛?
闅忓悗 `stop()` 姝ｅ父锛?s 鍐?poweroff 鍐欎笉鍑哄幓灏卞己鏉€ QEMU锛夈€?

> 寤鸿锛氬崟娆?`write()` 涓嶈瓒呰繃鍑犲崄 KB锛涘ぇ娈靛唴瀹瑰垎鍧楀啓锛屽苟鍦ㄦ敹鍒?`WRITE_PARTIAL`
> 鏃朵粠"宸插啓瀛楄妭鏁?锛圓ndroid 鐨?`written` 瀛楁锛? 鑷鍒囧垎鐨勪綅缃户缁€?

#### `sendKey({ key, repeat? })`

| 鍒嗙粍 | 閿?|
|---|---|
| 鎺у埗閿?| `ctrl+a` 鈥?`ctrl+z` |
| 缂栬緫 | `enter`銆乣tab`銆乣shift+tab`銆乣backspace`銆乣escape`銆乣space` |
| 鍏夋爣/缈婚〉 | `up/down/left/right/home/end/pageup/pagedown/insert/delete` |
| 鍔熻兘閿?| `f1` 鈥?`f12` |
| 鐗规畩 | `pause`銆乣break` |

`repeat` 1..100锛涢敭鍚嶅ぇ灏忓啓涓嶆晱鎰燂紝鎺ュ彈 `return`/`esc`/`pgup`/`pgdn`/`del`/`ins`銆?

### 3.5 `exec({ command, timeoutMs? })` 鈫?`LinuxExecResult`

```ts
interface LinuxExecResult {
  code: number;        // 閫€鍑虹爜锛涜秴鏃?iOS=-3銆丄ndroid=-1锛涗腑鏂?130
  stdout: string;
  stderr: string;      // iOS 鐩墠涓?stdout 鍚堝苟锛屾亽涓虹┖
  durationMs: number;
  timedOut: boolean;
  interrupted: boolean;
}
```

- 鍚屼竴鏃跺埢鍙厑璁镐竴涓?`exec()`锛沬OS 绗簩涓細绔嬪埢 `BUSY`锛孉ndroid 浼氭帓闃燂紱
- 瓒呮椂浼?kill 鎺夊懡浠わ紙**Android 2026-12-04 璧?*锛氳秴鏃?涓柇閮戒笉浼氬牭浣忓悗缁?exec锛夛紱
- iOS 鎵ц `sendKey('ctrl+c')`/`break` 浼氱珛鍒昏繑鍥?`{code:130, interrupted:true}`锛?
- **Android 鐨?exec 涓嶈蛋缁堢**锛堣涓嬶級锛屾墍浠ュ懡浠よ緭鍑?*涓嶄細**鍑虹幇鍦?`consoleOutput`锛?
  鐢ㄦ埛缁堢鐨?`write()`/`sendKey()` 琛屼负涓嶅彈褰卞搷銆?

- **杈撳嚭鏈変笂闄?*锛氬崟鏉″懡浠ょ殑 stdout/stderr 鍚勮嚜鏈€澶?**8 MiB**锛岃秴鍑轰細琚埅鏂苟甯︿笂
  `[capinux: output truncated鈥` 鏍囪锛圓ndroid 璇绘枃浠舵椂鎴柇锛沬OS 淇濈暀灏鹃儴 8 MiB锛夈€?
  杩欐牱 `cat` 涓€涓ぇ鏂囦欢涓嶄細鎶?App 鍐呭瓨鎵撶垎銆傝澶勭悊鏇村ぇ鐨勮緭鍑猴紝璇锋妸缁撴灉鍐欒繘
  `getShareDir()` 鐨勫叡浜洰褰曘€佺敱瀹夸富鍒嗗潡璇诲彇銆?

#### Android 鐨?exec 閫氶亾锛?026-12-04 閲嶅仛锛?

鏃╂湡瀹炵幇鎶婂懡浠ゅ啓杩涚敤鎴风粓绔紙`/dev/ttyAMA0`锛夛紝浜庢槸 Ctrl-C 浼氭墦涔?tty 鐨勫墠鍙拌繘绋嬬粍锛?
鎶婁氦浜?shell 涓€璧峰甫璧?鈥斺€?琛ㄧ幇涓?涓柇涔嬪悗涓嬩竴娆?exec 姘歌繙绛変笉鍒拌緭鍑?锛堟椂搴忕珵鎬侊紝淇笉骞插噣锛夈€?
鐜板湪鏀规垚**鏂囦欢閫氶亾**锛屽交搴曞拰 tty 瑙ｈ€︼細

```
瀹夸富    鈫?share/.capinux-exec/req-<id>          锛堟枃浠跺唴瀹瑰氨鏄懡浠わ級
瀹㈡埛鏈? 鈫?/run/exec-agent.sh锛坰etsid 甯搁┗锛?0ms 杞锛?
             ( . req-<id>; rc=$?; rm -f req-<id>; exit $rc )
                 > out-<id> 2> err-<id> &
             杞 kill-<id> 鈫?kill -9 -$child锛堟暣缁勶紝瀛愯繘绋嬩笉浼氭畫鐣欙級
             鍐?code-<id>.tmp 鍐?mv 鎴?code-<id>锛堝師瀛愶級
瀹夸富    鈫?杞 code-<id>锛岃 out/err/code锛屾竻鐞?
```

- 涓柇锛歚sendKey('ctrl+c')` 鍦?exec 鏈熼棿鍙槸**鍒涘缓 `kill-<id>`**锛屼笉寰€ tty 鍐?0x03锛?
- 瓒呮椂鍚屾牱浼?kill锛屽苟绛変唬鐞嗘敹灏撅紙鏈€澶?3s锛夛紝鎵€浠ヨ秴鏃跺悗涓嬩竴娆?exec 绔嬪埢鍙敤锛?
- 浠ｇ悊娌¤捣鏉ワ紙9p 娌℃寕涓婄瓑锛変細蹇€熷け璐ワ細`EXEC_AGENT_UNAVAILABLE`锛?
- 浠ｄ环锛氬崟娆?exec 绾?**2.5s**锛圱CG 涓嬭捣杩涚▼ + 9p 寰€杩旓級锛屾瘮鏃х粓绔柟寮忔參锛?
  浣嗘崲鏉ョ殑鏄?涓柇/瓒呮椂涔嬪悗涓嶄細鍗℃"銆?

#### 寤惰繜锛歚write()`锛堢粓绔級vs `exec()`锛圓PI锛夆€斺€?鍔″繀鍒嗘竻

**鍙湁 `exec()` 鎱紱寰€缁堢閲屽啓鍛戒护锛堜篃灏辨槸鐢ㄦ埛鎵嬪姩杈撳叆鐨勯偅鏉¤矾寰勶級鏄揩鐨勩€?*
鐪熸満锛坅rm64锛孮EMU TCG锛夊疄娴嬶細

| 璺緞 | 鍛戒护 | 寤惰繜 |
|---|---|---|
| `write({data:'echo X\n'})` 鈫?绛?`consoleOutput` 閲屽嚭鐜?`X` | `echo` | **15鈥?6 ms** |
| 鍚屼笂 | `ls -al /etc \| head -3` | **225 ms** |
| `exec({command:'echo X'})` | `echo` | **1640鈥?495 ms** |

**涓轰粈涔堝樊杩欎箞澶?*

缁堢璺緞锛氬懡浠よ窇鍦ㄥ父椹荤殑浜や簰 shell 閲?鈥斺€?**闆惰疆璇€侀浂棰濆 fork銆侀浂鏂囦欢寰€杩?*锛?
`echo` 鏄?shell 鍐呭缓锛沗ls` 鍙?fork 涓€娆★紙TCG 涓嬩竴娆?fork 鈮?200鈥?00ms锛夈€?

`exec()` 璺緞锛氳蛋涓婇潰鐨?9p 鏂囦欢閫氶亾锛屼竴鏉″懡浠よ浠樺嚭锛?

| 寮€閿€ | 瀹炴祴 |
|---|---|
| 浠ｇ悊杞鍙栦欢锛坄sleep 0.05` 姣忚疆瑕?fork 涓€娆?busybox锛?| 鈮?300 ms/杞?|
| 鐢ㄥ瓙 shell 鎵ц鍛戒护锛堜负浜嗚兘鏁寸粍 kill锛?| 鈮?300 ms |
| 鍥炲啓 `out` / `err` / `code` 涓変釜 9p 鏂囦欢 | 鈮?150 ms/涓?|
| 绛夊緟寰幆閲岀殑 `sleep` 杞 | 鈮?300鈥?40 ms/杞?|

鏍瑰洜鏄?**QEMU TCG 绾蒋浠舵ā鎷?ARM锛歠ork/exec 鈮?300ms**锛堝鎴锋満鍐呭熀鍑嗭細鏈湴鏂囦欢鍒涘缓 120ms銆?
9p 鏂囦欢鍒涘缓 146ms銆佸瓙 shell 298ms銆乣sleep 0.02` 340ms銆乣/bin/true` 474ms锛夈€?
瀹夸富渚у彲蹇界暐锛堝啓璇锋眰 3鈥?ms銆佽缁撴灉 2鈥?ms锛夈€?

**涓轰粈涔?exec 涓嶇洿鎺ョ敤缁堢閭ｆ潯蹇矾寰?*

鏃╂湡瀹炵幇灏辨槸閭ｄ箞鍋氱殑锛坋xec 鍐欒繘 `ttyAMA0`锛夛紝缁撴灉鏄渶鍒濋偅涓?bug锛?
Ctrl-C 鎵撲贡 tty 鐨勫墠鍙拌繘绋嬬粍锛屾妸浜や簰 shell 涓€璧峰甫璧帮紝涔嬪悗 exec 姘镐箙瓒呮椂銆?
exec 璧扮嫭绔嬫枃浠堕€氶亾鏄?*涓烘纭€т粯鐨勬€ц兘浠ｄ环**锛屼笉鏄疄鐜扮己闄枫€?

**寤鸿锛堟寜鐢ㄩ€旈€夛級**

| 鐢ㄩ€?| 鐢ㄥ摢涓?| 寤惰繜 |
|---|---|---|
| 缁堢 UI銆佷氦浜掑紡鍛戒护銆侀渶瑕佹祦寮忚緭鍑?| `write()` + 鐩戝惉 `consoleOutput` | 15鈥?50 ms |
| 涓€娆℃€у彇缁撴灉锛堣 `code`/`stdout`/`stderr`銆佽瓒呮椂銆佽闅旂锛?| `exec()` | ~2 s |
| 闇€瑕佷腑鏂鍦ㄨ窇鐨勫懡浠?| `exec()` + `sendKey('ctrl+c')` | 绔嬪嵆杩斿洖 130 |

涓よ€呬簰涓嶅共鎵帮細exec 鐨勮緭鍑轰笉浼氳繘 `consoleOutput`锛岀粓绔噷鏁插懡浠や篃涓嶄細琚?exec 鍗′綇銆?

> 杩樿兘鎶?exec 浼樺寲鍒?~1s锛堝悎骞剁粨鏋滄枃浠躲€佺瓑寰呭惊鐜崲 `wait` + 鍚庡彴鐪嬮棬鐙楋級锛?
> 浣?*鍒颁笉浜?40ms 閭ｄ竴妗?* 鈥斺€?閭ｉ渶瑕?鍦ㄥ父椹?shell 閲岀洿鎺ユ墽琛?锛屼篃灏辨槸鍥炲埌鍐?tty 鐨勮€佽矾锛?
> 浼氶噸鏂板紩鍏?涓柇鍚庡崱姝?銆傚綋鍓嶇増鏈紙2026-12-04锛夐€夋嫨淇濇寔绋冲畾锛屾帴鍙?~2s銆?

### 3.6 `getShareDir()`

```ts
const share = await Linux.getShareDir();
// Android: hostPath=<files>/linuxvm/share, guestPath=/mnt/host, available=true
// iOS:     hostPath=<Documents>/linuxvm/share, guestPath=/mnt/host,
//          mounted=true, available=true
```

- Android锛?p over virtio锛?
- iOS锛歳ealfs 鐩存帴鎸傝浇锛屽弻鍚戝疄鏃讹紱`share/` 鍦?`ish-root` 澶栭潰锛岄噸瑁?App 涓嶄涪锛?
- 鍐欏叆 `hostPath` 鍚庡鎴锋満绔嬪埢鑳藉湪 `/mnt/host` 璇诲埌锛涘弽杩囨潵瀹㈡埛鏈哄啓 `/mnt/host`锛?
  瀹夸富鐩存帴璇?`hostPath`銆?

### 3.7 绔彛杞彂锛坄setPortForward` / `setPortForwardEnabled` / `removePortForward` / `listPortForwards`锛?

鎶婂鎴锋満閲岀殑 TCP 鏈嶅姟鏆撮湶鍒?*瀹夸富 loopback**锛?

- **Android锛圦EMU hostfwd锛?*锛氬涓?`127.0.0.1:<hostPort>` 鈫?瀹㈡満 **`10.0.2.15:<guestPort>`**锛堝鏈?eth0 鐨?IP锛夈€?
  鎵€浠ュ鏈洪噷鐨勬湇鍔″繀椤荤洃鍚?`10.0.2.15` 鎴?*鎵€鏈夊湴鍧€**锛坄0.0.0.0` / 鍙屾爤 `::`锛沚usybox `nc -l` 榛樿灏辨槸 `::`锛夈€?
  **鍙洃鍚?`127.0.0.1` 浼氳繛涓嶄笂**锛歈EMU 鐨?hostfwd 杩炵殑鏄鏈?IP锛屼笉鏄鏈?loopback銆?
- **iOS锛堝涓讳晶 TCP 浠ｇ悊锛?*锛氬涓?`127.0.0.1:<hostPort>` 鈫?瀹㈡満 `127.0.0.1:<guestPort>`銆?
  iOS 鐨勫鏈?socket 灏辨槸瀹夸富 socket锛屾墍浠ュ鏈烘湇鍔＄洃鍚?`127.0.0.1` 鎴栨墍鏈夊湴鍧€閮藉彲浠ャ€?

> 鍙敮鎸?TCP锛屽彧缁戝畾**瀹夸富** `127.0.0.1`锛屼笉浼氭毚闇插埌灞€鍩熺綉锛沀DP 鏆備笉鏀寔銆?
> 姣忔潯瑙勫垯鐨勬柟鍚戦兘鏄€屽涓?鈫?瀹㈡満銆嶏紱澶氭潯瑙勫垯鍙互鍚屾椂瀛樺湪锛堣涓嬶級銆?

#### API

```ts
await Linux.start();

// 璁剧疆/瑕嗙洊涓€鏉¤鍒欙紝enabled 榛樿 true
const rule = await Linux.setPortForward({ hostPort: 28080, guestPort: 80 });
// { hostPort: 28080, guestPort: 80, enabled: true, active: true }

// 鍗曠嫭寮€鍏筹紙瑙勫垯蹇呴』宸插瓨鍦級
await Linux.setPortForwardEnabled({ hostPort: 28080, enabled: false });
await Linux.setPortForwardEnabled({ hostPort: 28080, enabled: true });

// 鏌ョ湅/鍒犻櫎
const { forwards } = await Linux.listPortForwards();
await Linux.removePortForward({ hostPort: 28080 });
```

| 鏂规硶 | 鍙傛暟 | 杩斿洖 |
|---|---|---|
| `setPortForward` | `{ hostPort, guestPort, enabled? }` | `{ hostPort, guestPort, enabled, active }` |
| `setPortForwardEnabled` | `{ hostPort, enabled }` | `{ hostPort, guestPort, enabled, active }` |
| `removePortForward` | `{ hostPort }` | `{ removed: 1 \| 0 }`锛?=鍒犳帀浜嗭紝0=鏈潵娌℃湁锛?|
| `listPortForwards` | 鈥?| `{ forwards: [...] }` |

瑙勫垯鍙互鍦?`start()` **涔嬪墠**璁剧疆锛宻tart 鎴愬姛鍚庝細鑷姩鍚敤锛沗stop()` 浼氬仠姝㈢洃鍚絾淇濈暀瑙勫垯锛?
涓嬫 `start()` 鎭㈠锛沗reset()` 浼氭竻绌烘墍鏈夎鍒欍€俙hostPort` 涓嶈兘绛変簬 `guestPort`锛涘悓涓€
`hostPort` 閲嶅璁剧疆浼氳鐩栨棫瑙勫垯銆俰OS 渚у鏋?host/guest 閮芥病鍙橈紝閲嶅 `setPortForward`
鍙洿鏂?enabled銆佸鐢ㄧ幇鏈?listener锛屼笉浼?stop/start锛堥伩鍏?`NWListener.cancel()` 寮傛閲婃斁
绔彛瀵艰嚧绱ф帴 bind 鎶?`EADDRINUSE`锛夛紱鍙湁 guestPort 鍙樺寲鎵嶉噸寤猴紝骞剁瓑鏃?listener 鐪熸
cancelled 鍚庡啀缁戝畾銆?

#### 澶氫釜绔彛

```ts
// Android锛氬惎鍔ㄦ椂鐢ㄩ€楀彿鍒嗛殧鐨勫瓧绗︿覆涓€娆￠厤缃鏉★紙瑙勫垯杩涘叆鍚屼竴寮犺〃锛屽彲 list/remove锛?
await Linux.start({ forwardPorts: '28991:19991,28992:19992' });

// 鍙岀锛氳繍琛屾椂閫愭潯鍔狅紙鍙互涓€鐩村姞锛?
await Linux.setPortForward({ hostPort: 28993, guestPort: 19993 });
await Linux.setPortForward({ hostPort: 28994, guestPort: 19994 });

const { forwards } = await Linux.listPortForwards(); // 鍖呭惈鍚姩鍙傛暟鍜岃繍琛屾椂瑙勫垯
```

- 涓婇檺锛歩OS 纭€?**64** 鏉★紱Android 娌℃湁鏄惧紡鏉℃暟涓婇檺锛堟寜 64 鏉¤璁″嵆鍙級銆?
- `forwardPorts` 鍙敮鎸?**Android**锛坕OS 蹇界暐瀹冿紝璇风敤 `setPortForward`锛夈€?
- 鍚姩鍙傛暟閲岀殑瑙勫垯涔熶細鍑虹幇鍦?`listPortForwards()` / `getStatus().portForwards` 閲岋紝
  鍙互鐢?`setPortForwardEnabled()` 寮€鍏炽€乣removePortForward()` 鍒犻櫎锛堣繑鍥?`removed: 1`锛?
  鏈潵涓嶅瓨鍦ㄥ垯杩斿洖 `removed: 0`锛屼笉浼氣€滃亣鎴愬姛鈥濓級銆?

`enabled` 鏄?*鏈熸湜鐘舵€?*锛宍active` 鏄?*褰撳墠鏄惁鐪熺殑鍦ㄧ洃鍚?*锛歚stop()` 鍚庤鍒欎粛鍦紝
`enabled` 浠嶄负 true锛屼絾 `active` 涓?false銆俙getStatus().portForwards` 涔熷甫杩欎袱涓瓧娈点€?

#### 鎺ㄨ崘璋冪敤椤哄簭锛堟渶閲嶈锛?

```ts
// 1. 鍏堝惎鍔?VM锛坆oot/shell 灏辩华锛?
await Linux.start();

// 2. 鍐嶅湪瀹㈡埛鏈洪噷鍚姩鏈嶅姟锛岀‘璁ゅ畠鐪熺殑鍦?listen
await Linux.exec({ command: 'nc -l -p 18080' }); // 鎴?nginx/python -m http.server 绛?

// 3. 鏈€鍚庤缃浆鍙戯紙榛樿 enabled=true锛?
await Linux.setPortForward({ hostPort: 28080, guestPort: 18080 });

// 4. 瀹夸富璁块棶
//    http://127.0.0.1:28080/

// 5. 鐢ㄥ畬鍏抽棴/鍒犻櫎
await Linux.setPortForwardEnabled({ hostPort: 28080, enabled: false });
await Linux.removePortForward({ hostPort: 28080 });
```

涓轰粈涔堣繖涓『搴忔渶濂斤細

- `start()` 涔嬪墠璁剧疆涔熻兘宸ヤ綔锛堣鍒欎細琚繚瀛橈紝boot 鍚庢仮澶嶇洃鍚級锛屼絾姝ゆ椂瀹夸富绔彛宸茬粡琚?
  浠ｇ悊鍗犱綇锛岃€?guest 鏈嶅姟杩樻病璧锋潵锛屾祻瑙堝櫒浼氣€滆繛涓婁絾娌″搷搴斺€濓紱
- `setPortForward()` 榛樿 `enabled:true`锛?*涓嶉渶瑕?*鍐嶇偣涓€娆♀€滃紑鍚浆鍙戔€濓紱
  鍐嶇偣鍙槸骞傜瓑鏇存柊锛屼笉浼氶噸鏂扮粦瀹氾紱
- 鍏堢‘璁?guest 鏈嶅姟宸插惎鍔紝鍐嶈缃浆鍙戯紝鏈€瀹规槗瀹氫綅鈥滄槸杞彂闂杩樻槸鏈嶅姟娌¤捣鏉モ€濄€?

#### 骞冲彴瀹炵幇

| | Android | iOS |
|---|---|---|
| 瀹炵幇 | QEMU user-net `hostfwd`锛岄€氳繃 QEMU HMP monitor 鍔ㄦ€?`hostfwd_add/remove` | App 鍐?`Network.framework` TCP 浠ｇ悊锛岃浆鍙戝埌 guest loopback |
| 鍚姩鏃?| 宸插惎鐢ㄨ鍒欏啓杩?`-netdev ...,hostfwd=...` | `start()` 鎴愬姛鍚庢寜瑙勫垯鍚姩鐩戝惉 |
| 杩愯鏃?| monitor `hostfwd_add net0 tcp:127.0.0.1:<host>-:<guest>`锛沄M 鍚姩/鍋滄涓繑鍥?`BUSY_STARTING` | 鏂板缓/閿€姣?`NWListener`锛涘惎鍔ㄥけ璐ヤ細鍥炴粴/鎶ラ敊 |
| 鍓嶆彁 | QEMU 宸插惎鍔紱瀹夸富绔彛鏈鍗犵敤 | 瀹㈡埛鏈?shell 宸茶繍琛岋紱瀹夸富绔彛鏈鍗犵敤 |

#### 绀轰緥锛氳闂鎴锋満 HTTP

```ts
await Linux.start();
await Linux.exec({
  command: 'mkdir -p /tmp/www; echo hello > /tmp/www/index.html; ' +
           '(while true; do printf "HTTP/1.1 200 OK\r\nContent-Length: 3\r\n\r\nOK\n" | nc -l -p 18080; done) >/dev/null 2>&1 &',
});
await Linux.setPortForward({ hostPort: 28080, guestPort: 18080 });
// 瀹夸富娴忚鍣?curl: http://127.0.0.1:28080/
```

#### 宸插疄娴嬶紙iOS 26.5 妯℃嫙鍣級

- guest 鐢?`nc -l -p 18080` 璧锋湇鍔★紝`setPortForward({hostPort:28080,guestPort:18080})`锛?
- 瀹夸富 `curl http://127.0.0.1:28080/` 鈫?`HTTP/1.1 200 OK` + `OK`锛?
- `setPortForwardEnabled(false)` 鈫?curl `Failed to connect`锛?
- 鍐?`enable` 鈫?curl 鎭㈠锛?
- `removePortForward` 鍚?`listPortForwards().forwards === []`銆?

#### 鈿狅笍 娴嬭瘯娉ㄦ剰浜嬮」锛氫笉瑕佸湪 iOS 妯℃嫙鍣ㄩ噷鎵撳紑 Safari

**姝ｇ‘鍋氭硶锛坕OS 妯℃嫙鍣級锛?*

1. App 淇濇寔鍦?Linux 瀹為獙鍙板墠鍙帮紱
2. 鐐光€滀竴閿?HTTP 娴嬭瘯鈥濓紝鎴栧厛鍚姩 guest 鏈嶅姟骞惰缃浆鍙戯紱
3. 鍦?**Mac 鐨?Safari/缁堢** 璁块棶锛?
   ```bash
   curl -i http://127.0.0.1:28080/
   # 鎴?open -a Safari http://127.0.0.1:28080/
   ```

**閿欒鍋氭硶锛?*

- **涓嶈鍒囧埌 iOS 妯℃嫙鍣ㄩ噷鐨?Safari 鎵撳紑 `http://127.0.0.1:28080/`**銆?
  涓€鏃﹀垏鍒?Safari锛孉pp 杩涘叆鍚庡彴锛宨OS 鍙兘鎸傝捣 `NWListener`/App 杩涚▼锛岀鍙ｈ浆鍙戝氨浼氬仠锛?
  Safari 浼氫竴鐩磋浆鍦堬紱杩欎笉鏄浆鍙戦€昏緫澶辫触銆?
- 鍚岀悊锛屾祴璇曟湡闂翠笉瑕佹妸 App 鍒囧埌鍚庡彴锛屼篃涓嶈閿佸睆銆?

**濡傛灉 Mac Safari 浠嶇劧涓€鐩村姞杞斤細**

1. 鍏堢敤 `curl -v http://127.0.0.1:28080/` 纭鏄惁鏈夊搷搴旓紱
2. 妫€鏌?guest 鏈嶅姟鐨?HTTP 澶达細`Content-Length` 蹇呴』鍜屽疄闄?body 涓€鑷达紝骞跺姞
   `Connection: close`锛屽惁鍒?HTTP/1.1 keep-alive 浼氳 Safari 绛夛紱
3. 椤甸潰鏃х増鈥滀竴閿?HTTP 娴嬭瘯鈥濇浘澹版槑 `Content-Length: 10` 浣?body 鏄?11 瀛楄妭
   锛坄PORT-FWD-OK`锛夛紝Safari 浼氫竴鐩寸瓑锛涚幇宸叉敼涓?11锛屽苟鍔?`Connection: close` + `nc -w 1`锛?
4. 纭瀹夸富 `127.0.0.1:28080` 娌℃湁琚叾瀹冪▼搴忓崰鐢紱
5. 鐢?`listPortForwards()` 鐪嬭鍒?`active` 鏄惁涓?true銆?

Android 鐨?monitor 璺緞宸插疄鐜帮紝骞跺湪 arm64 鐪熸満涓婇獙璇侊紙瑙?`7.1` 鐨?`hostfwd_add` 涓庣鍙ｈ浆鍙戞暟鎹潰娴嬭瘯锛夈€?

椤甸潰閲岀殑 **Linux 瀹為獙鍙?鈫?绔彛杞彂** 鍖哄煙涔熸彁渚涗簡 `璁剧疆/寮€鍚?鍏抽棴/鍒楄〃/鍒犻櫎` 鍜?
**涓€閿?HTTP 娴嬭瘯** 鎸夐挳锛屾柟渚挎墜鍔ㄩ獙璇併€?

### 3.8 `reset({ deleteDisk?, deleteRootfs? })`

- Android锛氶噸寤?VM/鍒?`disk.img`锛?
- iOS锛氬彧鍒犳枃浠?+ 鏉€ shell锛?*涓嶄細閲嶆柊 boot**銆俠oot 鏄繘绋嬬骇涓€娆℃€у垵濮嬪寲锛屾墍浠?
  `deleteRootfs:true` 鍦ㄢ€滃凡 boot鈥濈殑杩涚▼閲屼細琚嫆缁濓紙`RESTART_APP_REQUIRED`锛夈€?

#### iOS 鐨勭姸鎬佷笌鍙墽琛岀殑鎿嶄綔

| 褰撳墠 `capish_start_state()` | 鍚箟 | `reset({deleteRootfs:true})` |
|---|---|---|
| 0 | idle锛欰pp 鍒氬惎鍔紝杩樻病 boot | 鉁?鍏佽锛涗笅娆?`start()` 浼氶噸鏂拌В鍖?|
| 1 | booting | 鉂?`BUSY_STARTING`锛堢瓑 start 瀹屾垚锛?|
| 2 | ready锛歜oot 杩囷紙鍗充娇宸茬粡 `stop()`锛?| 鉂?`RESTART_APP_REQUIRED`锛屽繀椤绘潃鎺?App 閲嶅紑 |
| 3 | failed锛氫笂娆?boot 澶辫触 | 鈿狅笍 浠ｇ爜浼氬浣嶇姸鎬佸苟鍒犳枃浠讹紝浣?iSH 鍙兘鍙垵濮嬪寲浜嗕竴鍗婏紱寤鸿閲嶅惎 App |

**鍒犻櫎骞堕噸寤?iOS rootfs 鐨勫畬鏁存祦绋嬶細**

1. 浠庣郴缁熶换鍔＄鐞嗗櫒**鏉€鎺?App**锛堜笉鏄彧 `stop()`锛夛紱
2. 閲嶆柊鎵撳紑 App锛?*涓嶈鍏?`start()`**锛?
3. 璋冪敤锛?
   ```ts
   await Linux.reset({ deleteRootfs: true, deleteDisk: true });
   ```
   浼氬垹闄わ細
   - `Documents/linuxvm/ish-root`锛堝鎴锋満 `/`锛?
   - `Documents/linuxvm/.rootfs-ok`锛堣В鍖?marker锛?
   - `Documents/linuxvm/boot.log`
   - 涓嶄細鍒犻櫎 `Documents/linuxvm/share` 鍜?rootfs 婧愬寘锛?
4. 鍐嶈皟鐢?`start()`锛屾彃浠朵細閲嶆柊瑙ｅ寘 rootfs銆侀噸鏂?boot锛?
   ```ts
   await Linux.start({ bootTimeoutMs: 180000 });
   await Linux.exec({ command: 'echo REBUILT-$((5+5))' }); // REBUILT-10
   ```
5. 濡傛灉 `reset()` 浠嶆姏 `RESTART_APP_REQUIRED`锛岃鏄庡綋鍓嶈繘绋嬪凡缁?boot 杩囷紝鍥炲埌绗?1 姝ャ€?

**鍙竻杩愯鏃躲€佷繚鐣?rootfs锛?*

```ts
await Linux.reset({ deleteRootfs: false, deleteDisk: true });
```

杩欎細鏉€ shell銆佸垹 `boot.log`锛屼繚鐣?`ish-root`锛涗箣鍚?`start()` 鍙噸鏂版媺 shell锛屼笉浼氶噸鏂拌В鍖呫€?

**瀹炴祴锛坕OS 26.5 妯℃嫙鍣級锛?*

- 鏈?boot 鏃?`reset({deleteRootfs:true, deleteDisk:true})` 鈫?鍒犻櫎 3 涓矾寰勶紝閲婃斁绾?8.6MB锛?
- 闅忓悗 `start()` 鈫?閲嶆柊瑙ｅ寘 + boot锛宍shellPid:2`锛?
- `exec('echo REBUILT-$((5+5))')` 鈫?`REBUILT-10`锛?
- 宸?boot 鏃跺啀 `reset({deleteRootfs:true})` 鈫?`RESTART_APP_REQUIRED`銆?

**涓轰粈涔堜笉鏀寔杩涚▼鍐呴噸寤猴細** iSH 鐨?`mount_root` / `become_first_process` 鍙兘鍋氫竴娆★紱
鍚屼竴杩涚▼浜屾 boot 鏈獙璇侊紝鍙兘鐩存帴宕?App銆俰OS 涔熶笉鍏佽 App 鑷繁缁堟/閲嶅惎锛屾墍浠ュ彧鑳界敱
鐢ㄦ埛鎵嬪姩鏉€ App 鍚庡啀 reset銆?

### 3.9 `getInfo()` / `getStatus()`

- `getInfo()`锛氬彂琛岀増/寮曟搸/鐗堟湰銆佽繍琛屾椂鏂囦欢瀛樺湪鎬с€乣runtimeExtracted`銆乣runtimeBundled`銆?
  `shareMounted`锛坕OS锛夈€乣state`銆?
- `getStatus()`锛歚state`銆乣running`銆乣shellPid`/`pid`銆乣startedAt`銆乣uptimeMs`銆乣memoryMb`銆?
  `cpus`銆乣persistence`銆乣lastError` 绛夈€俙vmState` 浜嬩欢涓ょ閮芥湁锛沗vmExited` 鍙湁 Android锛坕OS 鏄繘绋嬪唴妯℃嫙锛屾病鏈夌嫭绔嬬殑 VM 杩涚▼閫€鍑猴紱shell 鎰忓閫€鍑轰細閫氳繃 `vmState` 鍥炶惤 `stopped` 浣撶幇锛夈€?

### 3.10 apk 婧愶紙`setApkMirror` / `getApkMirror`锛?

瀹㈡埛鏈洪粯璁ょ敤瀹樻柟 CDN锛坄dl-cdn.alpinelinux.org`锛夈€傚浗鍐呯綉缁滀笅 `apk update` / `apk add`
浼氬緢鎱紝杩欓噷鍙互鎹㈡垚浠绘剰闀滃儚锛?

```ts
// base 鍦板潃锛氬鎴锋満浼氳嚜鍔ㄨˉ鎴?<base>/v<major.minor>/main 涓?.../community
await Linux.setApkMirror({ url: 'https://mirrors.tuna.tsinghua.edu.cn/alpine' });

// 鎴栬€呯洿鎺ョ粰瀹屾暣鐨?repositories 鍐呭锛堝琛岋級
await Linux.setApkMirror({
  lines: [
    'https://mirrors.aliyun.com/alpine/v3.25/main',
    'https://mirrors.aliyun.com/alpine/v3.25/community',
  ],
});

// 鎭㈠鍑哄巶榛樿婧?
await Linux.setApkMirror({});

const cur = await Linux.getApkMirror();
// { url: 'https://mirrors.tuna.tsinghua.edu.cn/alpine', lines: [...], configured: true }
```

- 杩斿洖鍊硷細`{ url, lines, configured, applied }`锛宍applied` 琛ㄧず鏄惁宸插湪杩愯涓殑瀹㈡埛鏈洪噷绔嬪嵆鐢熸晥锛?
- 閰嶇疆鍐欏湪**9p 鍏变韩鐩綍**鐨?`.capinux-mirror` 閲岋紝鎵€浠?**ram / disk 涓ょ妯″紡閲嶅惎鍚庨兘淇濈暀**锛?
  瀹㈡埛鏈哄紑鏈烘椂浼氳嚜鍔ㄥ簲鐢紙`/etc/capinux/apply-mirror.sh`锛夛紱
- 铏氭嫙鏈烘病鍚姩鏃朵篃鍙互璋冪敤锛屽彧鏄瓨閰嶇疆锛坄applied:false`锛夛紱
- 鎭㈠榛樿婧愮敤 `setApkMirror({})`锛?
- 骞冲彴宸紓锛欰ndroid 鍐欏埌 9p 鍏变韩鐩綍鍐嶇敱瀹㈡埛鏈哄紑鏈哄簲鐢紱iOS 鏄?realfs锛堝鎴锋満 `/` 灏辨槸瀹夸富
  `ish-root/`锛夛紝鐩存帴鍐?`<root>/etc/apk/repositories`锛屽悓鏍峰湪姣忔 `start()` 鍚庤嚜鍔ㄩ噸鏂板簲鐢ㄣ€?

#### 涓轰粈涔?`apk add` 杩欎箞鎱紙瀹炴祴鏁版嵁锛宎rm64 鐪熸満锛?

```
apk update                        54.6 s
apk add --no-cache python3       110.9 s   鈫?OK: 50.2 MiB in 33 packages
apk add --no-cache file           72.5 s   鈫?OK: 18.3 MiB in 18 packages
```

鍘熷洜鎸夊奖鍝嶄粠澶у埌灏忥細

| 鍘熷洜 | 璇存槑 |
|---|---|
| **瀹㈡埛鏈烘槸绾蒋浠舵ā鎷燂紙QEMU TCG锛?* | 姣忔潯鎸囦护閮借瑙ｉ噴鎵ц锛岃В gzip / 鏍￠獙 sha256 / 鍐欐枃浠惰繖浜?CPU 娲诲湪 arm64 鎵嬫満涓婃參 10鈥?0 鍊?|
| **APKINDEX 瑙ｆ瀽** | `apk update` 瑕佽В鍘嬪苟瑙ｆ瀽 main + community 涓や釜绱㈠紩锛垀1 涓囨潯鍖咃級锛岃繖涓€姝ュ嚑涔庡叏鏄?CPU锛屾墍浠ユ崲闀滃儚涔熷揩涓嶄簡锛堥暅鍍?58.7s vs 榛樿 50.1s锛?|
| **鍖呬綋绉?* | `python3` 杩炰緷璧?33 涓寘 / 50 MiB锛宍file` 18 MiB锛涗笅杞藉彧鍗犲叾涓竴灏忛儴鍒?|
| **`--no-cache` 姣忔閮介噸鏂版媺绱㈠紩** | ram 妯″紡涓嬬储寮曚笉钀界洏锛屾瘡娆?`apk add --no-cache` 閮借閲嶆柊 `update` |
| **棣栨鍚姩瑙ｅ寘 rootfs** | disk 妯″紡绗竴娆″惎鍔ㄨ mkfs + RAM 鏆傚瓨 + 鎷风洏锛堢害 50鈥?0 绉掞級锛屼箣鍚庝笉鍐嶉噸澶?|

**鎬庝箞鍙樺揩**

1. 鐢?**disk 妯″紡**锛坄start({ rootfsMode: 'disk' })`锛夛細绱㈠紩鍜屽寘閮藉湪纾佺洏涓婏紝
   鍚庣画 `apk add` 涓嶅啀閲嶆柊 `apk update`锛岄噸鍚篃淇濈暀锛?
2. 涓嶉渶瑕佹渶鏂扮储寮曟椂鐢?`apk add`锛堜笉甯?`--no-cache`锛夛紝鍛戒腑缂撳瓨鏇村揩锛?
3. 缃戠粶鎱?琚鏃剁敤 `setApkMirror()` 鎹㈠浗鍐呴暅鍍忥紙瀵逛笅杞介樁娈垫湁鏁堬紝瑙ｆ瀽闃舵鏃犺В锛夛紱
4. 澶у寘锛坄python3`銆乣gcc` 绛夛級棰勭暀 1鈥? 鍒嗛挓锛屽埆褰撳畠鍗℃锛?
5. 鐪熻棰戠箒瑁呭寘锛屽缓璁湪 disk 妯″紡涓嬩竴娆℃€ц濂藉啀鏃ュ父浣跨敤銆?

### 3.11 浜嬩欢

| 浜嬩欢 | Android | iOS | 璇存槑 |
|---|---|---|---|
| `consoleOutput` | 鉁?stdout/stderr | 鉁?浠?stdout锛坰tderr 鍚堝苟锛?| 娴佸紡缁堢杈撳嚭锛?*鍘熷鎺у埗搴忓垪**锛堜笉杩囨护锛夛紱绾枃鏈鐢?`capacitor-linux/utils` 鐨?`ansiStrip` / `AnsiStreamFilter` |
| `vmState` | 鉁?| 鉁?| 鐘舵€佸彉鍖栵紙涓ょ閮藉彂锛沬OS 鐢遍攣淇濇姢鐨?`state` 灞炴€у湪 setter 閲屽彂锛?|
| `vmExited` | 鉁?| 鉂?| VM/杩涚▼閫€鍑?|
| `engineLog` | 鉁?| 鉂?| QEMU/iSH 寮曟搸鏃ュ織 |

### 浣跨敤渚?

涓嬮潰鏄竴涓畬鏁村彲杩愯鐨?Vue 缁勪欢鐗囨锛堝彇鑷祴璇曢〉鐨勩€孡inux 瀹為獙鍙般€嶏級锛岃鐩栧惎鍔?鍋滄/閲嶅惎銆佺姸鎬佷笌杩愯鏃朵俊鎭€佸叡浜洰褰曘€佺鍙ｈ浆鍙戙€佸懡浠ゆ墽琛屼笌娴佸紡缁堢銆傚彲浠ョ洿鎺ュ弬鑰冩垨瑁佸壀鍚庝娇鐢ㄣ€?

```vue
<section class="card">
  <h2>Linux 瀹為獙鍙帮紙QEMU + 绂荤嚎 Alpine Linux锛?/h2>
  <div class="actions">
    <button @click="linStart">鍚姩 VM</button>
    <button @click="linStop">鍋滄</button>
    <button @click="linRestart">閲嶅惎</button>
    <button @click="linShowStatus">鐘舵€?/button>
    <button @click="linShowInfo">杩愯鏃朵俊鎭?/button>
    <button @click="linShareDir">鍏变韩鐩綍</button>
    <label class="hint">
      rootfs锛?
      <select v-model="linRootfsMode">
        <option value="ram">鍐呭瓨锛堝揩锛岄噸鍚繕鍘燂級</option>
        <option value="disk">纾佺洏 2GB锛堟暣鐩樻寔涔呭寲锛岄娆″惎鍔ㄧ害 50鈥?0 绉掞級</option>
      </select>
    </label>
    <button @click="linClearOutput">娓呯┖杈撳嚭</button>
    <span class="hint">鐘舵€侊細{{ linState }}</span>
  </div>

  <div class="actions">
    <span class="hint">绔彛杞彂锛堝涓?127.0.0.1 鈫?瀹㈡埛鏈猴級锛?/span>
    <input
      v-model.number="linForwardHost"
      type="number"
      min="1"
      max="65535"
      placeholder="hostPort"
      style="width: 110px"
    />
    <span class="hint">鈫?/span>
    <input
      v-model.number="linForwardGuest"
      type="number"
      min="1"
      max="65535"
      placeholder="guestPort"
      style="width: 110px"
    />
    <button @click="linSetPortForward">璁剧疆杞彂</button>
    <button @click="linSetPortForwardEnabled(true)">寮€鍚浆鍙?/button>
    <button @click="linSetPortForwardEnabled(false)">鍏抽棴杞彂</button>
    <button @click="linListPortForwards">杞彂鍒楄〃</button>
    <button @click="linRemovePortForward">鍒犻櫎杞彂</button>
    <button @click="linTestPortForward">涓€閿?HTTP 娴嬭瘯</button>
  </div>
  <p class="hint">
    涓€閿祴璇曚細鍦ㄥ鎴锋満閲岀敤 busybox `nc` 璧蜂竴涓?HTTP 鏈嶅姟锛岃缃?{{ linForwardHost }} 鈫?
    {{ linForwardGuest }}锛屽苟璁?WebView 璇锋眰 `http://127.0.0.1:{{ linForwardHost }}/`銆?
    iOS 浼氳蛋瀹夸富渚?TCP 浠ｇ悊锛汚ndroid 璧?QEMU hostfwd銆傝嫢 WebView 琚?ATS/CORS 鎷︿綇锛?
    鐩存帴鍦ㄥ涓绘祻瑙堝櫒鎵撳紑鍚屾牱鐨勫湴鍧€鍗冲彲銆?
  </p>
  <div class="py-stdin">
    <input
      v-model="linCommand"
      @keyup.enter="linExec"
      placeholder="鍦?Linux 閲屾墽琛岀殑鍛戒护锛坋xec锛歴tdout/stderr 鍒嗗紑杩斿洖锛?
    />
    <button @click="linExec">鎵ц</button>
  </div>
  <div class="py-stdin">
    <input
      v-model="linStdinText"
      @keyup.enter="linSendStdin"
      placeholder="stdin锛氬啓杩涘鎴锋満鎺у埗鍙帮紙鐩稿綋浜庡湪缁堢閲屾暡閿洏锛?
    />
    <button @click="linSendStdin">鍙戦€?/button>
  </div>
  <div
    v-for="group in linKeyGroups"
    :key="group.label"
    class="actions key-group"
  >
    <span class="hint key-group-label">{{ group.label }}</span>
    <button v-for="key in group.keys" :key="key" @click="linSendKey(key)">{{ key }}</button>
  </div>
  <pre class="py-output">{{ linOutput }}</pre>
  <p class="hint">
    Alpine Linux 3.25 + 鍐呮牳 7.3.8锛圦EMU TCG 妯℃嫙锛宎rm64锛夛紝kernel/rootfs/QEMU 鍏ㄩ儴闅?APK
    绂荤嚎鍒嗗彂锛屽惎鍔ㄤ笉闇€瑕佺綉缁溿€傚鎴锋満鏄嫭绔嬭繘绋嬶細Linux 宕╂簝锛坘ernel panic / OOM锛夊彧鏉€
    QEMU锛孉pp 涓嶅彈褰卞搷銆俙apk add &lt;pkg&gt;` 闇€瑕?VM 缃戠粶锛圦EMU SLIRP锛岃蛋瀹夸富缃戠粶锛夈€?
  </p>
</section>

<script>
import { Linux } from 'capacitor-linux';
import { ansiStrip, AnsiStreamFilter } from 'capacitor-linux/utils';

export default {
  data() {
    return {
      linState: '鏈惎鍔?,
      linOutput: '',
      // 绾枃鏈鍥句笓鐢細蹇呴』璺?chunk 淇濇寔鐘舵€侊紝涓嶈兘姣忔 new
      linFilter: new AnsiStreamFilter(),
      linStdinText: '',
      linCommand: 'uname -a',
      linHandles: [],
      linListenersPromise: null,
      linRootfsMode: 'ram',
      linForwardHost: 28080,
      linForwardGuest: 18080,
      linInfo: null,
      linKeyGroups: [
        { label: '甯哥敤', keys: ['ctrl+c', 'tab', 'enter', 'escape', 'up', 'down'] },
      ],
    };
  },
  methods: {
async linEnsureListeners() {
  if (this.linHandles.length) return;
  // 鐢?in-flight Promise 闃查噸鍏ワ細蹇€熷弻鍑诲惎鍔ㄦ椂鍙敞鍐屼竴濂楃洃鍚櫒銆?
  if (this.linListenersPromise) return this.linListenersPromise;
  this.linListenersPromise = (async () => {
    const handles = [];
    try {
      handles.push(
        await Linux.addListener('consoleOutput', (ev) => {
          // 杩欎釜 <pre> 鏄函鏂囨湰瑙嗗浘锛氱敤鏈夌姸鎬佽繃婊ゅ櫒璺?chunk 鍓ユ帀 CSI/OSC/CR銆?
          this.linAppend(this.linFilter.feed(ev.data));
        }),
      );
      handles.push(
        await Linux.addListener('vmState', (ev) => {
          this.linState = ev.detail ? `${ev.state} (${ev.detail})` : ev.state;
        }),
      );
      handles.push(
        await Linux.addListener('vmExited', (ev) => {
          this.linAppend(
            `\n[VM 閫€鍑篯 code=${ev.code} uptime=${ev.uptimeMs}ms requested=${ev.requested} reason=${ev.reason}\n`,
          );
        }),
      );
      handles.push(
        await Linux.addListener('engineLog', (ev) => {
          this.linAppend(`[qemu] ${ev.line}\n`);
        }),
      );
      this.linHandles = handles;
    } catch (error) {
      // 娉ㄥ唽澶辫触鏃舵妸宸茬粡娉ㄥ唽鐨勬憳鎺夛紝閬垮厤鐣欎笅鍗婂鐩戝惉鍣?
      for (const h of handles) {
        try { void h.remove(); } catch (e) { /* ignore */ }
      }
      throw error;
    }
  })().finally(() => {
    this.linListenersPromise = null;
  });
  return this.linListenersPromise;
},

/** 鎵€鏈?Linux 杈撳嚭閮借蛋杩欓噷锛屼繚璇佺粺涓€鐨勬粴鍔ㄧ紦鍐蹭笂闄愩€?*/
linAppend(text) {
  this.linOutput += text;
  this.linTrimOutput();
},

linTrimOutput() {
  // 鎺у埗鍙颁細涓€鐩存定锛氳秴杩?60KB 灏卞彧鐣欐渶鍚?50KB锛堢粓绔涔夋湰鏉ヤ篃鏄粴鍔ㄧ紦鍐诧級
  if (this.linOutput.length > 60000) this.linOutput = this.linOutput.slice(-50000);
},

async linShowInfo() {
  try {
    this.linInfo = await Linux.getInfo();
    this.print('Linux 杩愯鏃朵俊鎭?, this.linInfo);
  } catch (error) {
    this.error('Linux.getInfo', error);
  }
},

async linShowStatus() {
  try {
    const [status, caps] = await Promise.all([Linux.getStatus(), Linux.getCapabilities()]);
    this.linState = status.running ? `${status.state} (running)` : status.state;
    this.print('Linux 鐘舵€?, { status, caps });
  } catch (error) {
    this.error('Linux.getStatus', error);
  }
},

async linStart() {
  try {
    await this.linEnsureListeners();
    const caps = await Linux.getCapabilities();
    if (!caps.supported) {
      this.linAppend(`\n[涓嶆敮鎸乚 ${(caps.reasons || []).join('; ')}\n`);
      return;
    }
    this.linState = '鍚姩涓€?;
    this.linFilter.reset();
    this.linAppend(
      '\n[鍚姩 VM] 棣栨鍚姩浼氬厛鎶?kernel/rootfs 瑙ｅ帇鍒?App 绉佹湁鐩綍锛堢害 18MB锛夛紝' +
      '鐒跺悗 QEMU 鐢?TCG 寮曞 Alpine锛岀湡鏈虹害 10鈥?0 绉掆€n',
    );
    const status = await Linux.start({
      memoryMb: 1024,
      cpus: 2,
      rootfsMode: this.linRootfsMode,
      diskSizeMb: 2048,
    });
    this.linState = status.state;
    this.linAppend('[VM 灏辩华] 鍙互鐩存帴鏁插懡浠わ紙at bottom锛夋垨鐐广€屾墽琛屻€峔n');
  } catch (error) {
    this.linState = '澶辫触';
    this.linAppend(`\n[鍚姩澶辫触] ${String((error && error.message) || error)}\n`);
  }
},

async linStop() {
  try {
    const status = await Linux.stop({ force: false });
    this.linState = status.state;
    this.linFilter.reset();
    this.linAppend('\n[宸插仠姝\n');
  } catch (error) {
    this.linAppend(`\n[鍋滄澶辫触] ${String((error && error.message) || error)}\n`);
  }
},

async linRestart() {
  try {
    await this.linEnsureListeners();
    this.linState = '閲嶅惎涓€?;
    this.linFilter.reset();
    const status = await Linux.restart({
      memoryMb: 1024,
      cpus: 2,
      rootfsMode: this.linRootfsMode,
      diskSizeMb: 2048,
    });
    this.linState = status.state;
    this.linAppend('\n[VM 宸查噸鍚痌\n');
  } catch (error) {
    this.linAppend(`\n[閲嶅惎澶辫触] ${String((error && error.message) || error)}\n`);
  }
},

async linSendStdin() {
  const text = this.linStdinText;
  if (!text) return;
  this.linStdinText = '';
  try {
    await Linux.write({ data: `${text}\n` });
  } catch (error) {
    this.linAppend(`\n[stdin 澶辫触] ${String((error && error.message) || error)}\n`);
  }
},

async linShareDir() {
  try {
    const share = await Linux.getShareDir();
    this.linInfo = share;
    this.print('Linux 鍏变韩鐩綍', share);
    this.linAppend(`\n[鍏变韩鐩綍] 瀹夸富 ${share.hostPath}  <->  瀹㈡埛鏈?${share.guestPath}\n`);
  } catch (error) {
    this.error('Linux.getShareDir', error);
  }
},

async linSetPortForward() {
  const host = Number(this.linForwardHost);
  const guest = Number(this.linForwardGuest);
  try {
    const rule = await Linux.setPortForward({ hostPort: host, guestPort: guest });
    this.linAppend(`\n[绔彛杞彂] ${JSON.stringify(rule)}\n`);
    await this.linListPortForwards();
  } catch (error) {
    this.linAppend(`\n[绔彛杞彂澶辫触] ${String((error && error.message) || error)}\n`);
  }
},

async linSetPortForwardEnabled(enabled) {
  const host = Number(this.linForwardHost);
  try {
    const rule = await Linux.setPortForwardEnabled({ hostPort: host, enabled });
    this.linAppend(`\n[绔彛杞彂 ${enabled ? '寮€鍚? : '鍏抽棴'}] ${JSON.stringify(rule)}\n`);
  } catch (error) {
    this.linAppend(`\n[绔彛杞彂寮€鍏冲け璐 ${String((error && error.message) || error)}\n`);
  }
},

async linListPortForwards() {
  try {
    const list = await Linux.listPortForwards();
    this.linAppend(`\n[绔彛杞彂鍒楄〃] ${JSON.stringify(list.forwards)}\n`);
  } catch (error) {
    this.linAppend(`\n[绔彛杞彂鍒楄〃澶辫触] ${String((error && error.message) || error)}\n`);
  }
},

async linRemovePortForward() {
  const host = Number(this.linForwardHost);
  try {
    await Linux.removePortForward({ hostPort: host });
    this.linAppend(`\n[绔彛杞彂] 宸插垹闄?hostPort=${host}\n`);
    await this.linListPortForwards();
  } catch (error) {
    this.linAppend(`\n[鍒犻櫎绔彛杞彂澶辫触] ${String((error && error.message) || error)}\n`);
  }
},

async linTestPortForward() {
  const host = Number(this.linForwardHost);
  const guest = Number(this.linForwardGuest);
  if (!Number.isInteger(host) || host < 1 || host > 65535 ||
      !Number.isInteger(guest) || guest < 1 || guest > 65535) {
    this.linAppend('\n[绔彛杞彂娴嬭瘯] hostPort/guestPort 蹇呴』鏄?1..65535\n');
    return;
  }
  if (host === guest) {
    this.linAppend('\n[绔彛杞彂娴嬭瘯] hostPort 涓嶈兘绛変簬 guestPort\n');
    return;
  }
  try {
    const status = await Linux.getStatus();
    if (!status.running) {
      this.linAppend('\n[绔彛杞彂娴嬭瘯] 璇峰厛鍚姩 VM\n');
      return;
    }
    // 瀹㈡埛鏈洪噷鐨勬渶灏?HTTP 鏈嶅姟锛氭瘡鎺ュ彈涓€娆¤繛鎺ュ氨鍥炰竴娆?200锛岀劧鍚庣户缁洃鍚€?
    // 鐢?CORS 澶磋 WebView 鐨?fetch 鑳借鍒板搷搴旓紱鐢?nc 鑰屼笉鏄?httpd锛屽洜涓?
    // 绮剧畝 rootfs 鐨?busybox 娌℃湁 httpd applet銆?
    // Content-Length 蹇呴』鍜?body 瀹屽叏涓€鑷达紱鍔?Connection: close 骞惰 nc 鍦?
    // 1s 绌洪棽鍚庨€€鍑猴紝鍚﹀垯 Safari 浼氭寜 HTTP/1.1 keep-alive 涓€鐩磋浆鍦堛€?
    const command =
      `(while true; do printf 'HTTP/1.1 200 OK\\r\\n` +
      `Content-Type: text/plain; charset=utf-8\\r\\n` +
      `Access-Control-Allow-Origin: *\\r\\nConnection: close\\r\\n` +
      `Content-Length: 11\\r\\n\\r\\nPORT-FWD-OK' ` +
      `| nc -l -p ${guest} -w 1; done) >/dev/null 2>&1 & echo PORT_FORWARD_SERVER_STARTED`;
    const server = await Linux.exec({ command, timeoutMs: 30000 });
    this.linAppend(`\n[绔彛杞彂娴嬭瘯] 瀹㈡埛鏈烘湇鍔★細${server.stdout.trim()}\n`);
    const rule = await Linux.setPortForward({ hostPort: host, guestPort: guest });
    this.linAppend(`[绔彛杞彂娴嬭瘯] 瑙勫垯锛?{JSON.stringify(rule)}\n`);
    await new Promise((resolve) => setTimeout(resolve, 800));
    try {
      const response = await fetch(`http://127.0.0.1:${host}/`, { cache: 'no-store' });
      const text = await response.text();
      this.linAppend(`[绔彛杞彂娴嬭瘯] 瀹夸富璁块棶鎴愬姛锛欻TTP ${response.status} ${text}\n`);
    } catch (error) {
      this.linAppend(
        `[绔彛杞彂娴嬭瘯] WebView fetch 澶辫触锛堝彲鑳借 ATS/CORS 鎷︼級锛歚 +
        `${String((error && error.message) || error)}\n` +
        `  璇峰湪瀹夸富娴忚鍣?缁堢璁块棶 http://127.0.0.1:${host}/\n`,
      );
    }
  } catch (error) {
    this.linAppend(`\n[绔彛杞彂娴嬭瘯澶辫触] ${String((error && error.message) || error)}\n`);
  }
},

async linSendKey(key) {
  try {
    await Linux.sendKey({ key });
  } catch (error) {
    this.linAppend(`\n[sendKey ${key} 澶辫触] ${String((error && error.message) || error)}\n`);
  }
},

async linExec() {
  const command = this.linCommand;
  if (!command) return;
  try {
    await this.linEnsureListeners();
    const result = await Linux.exec({ command, timeoutMs: 180000 });
    let summary = `\n[exec code=${result.code} ${result.durationMs}ms${result.timedOut ? ' TIMEOUT' : ''}]`;
    if (result.stdout) summary += `\n${ansiStrip(result.stdout)}`;
    if (result.stderr) summary += `\n[exec stderr]\n${ansiStrip(result.stderr)}`;
    this.linAppend(`${summary}\n`);
  } catch (error) {
    this.linAppend(`\n[exec 澶辫触] ${String((error && error.message) || error)}\n`);
  }
},

linClearOutput() {
  this.linOutput = '';
  this.linFilter.reset();
},
  },
};
</script>
```

---

## 4. Android 缁嗚妭

### 4.1 鎸佷箙鍖栨ā寮?

| 妯″紡 | 鍚姩 | 鎸佷箙鍖?| 閫傜敤 |
|---|---|---|---|
| `rootfsMode:'ram'`锛堥粯璁わ級 | ~25s | 鏃狅紙閲嶅惎杩樺師锛?| 涓存椂鍛戒护銆丆I |
| `rootfsMode:'disk'` | 棣栨 ~60s锛屼箣鍚?~40s | 鏁寸洏鎸佷箙锛坄disk.img`锛宻parse锛?| 瑁呭寘銆侀暱鏈熺幆澧?|

`diskSizeMb` 64..8192锛堥粯璁?disk 妯″紡 2048锛夛紱`disk.img` **鍙厑璁稿澶?*锛岀缉瀹逛細鎷掔粷锛?
閬垮厤鎴柇 ext4銆俙persistent:true` 鏄棫鍐欐硶锛岀瓑浠?`rootfsMode:'disk'`銆?

### 4.2 鍏变韩鐩綍

QEMU `-virtfs local,path=<files>/linuxvm/share,mount_tag=hostshare`锛屽鎴锋満 `/init`
鍔犺浇 `9pnet_virtio`/`9p` 鍚庢寕鍒?`/mnt/host`锛堣 `LinuxVm.buildCommand()` 涓?`init.sh`锛夈€傚鏋?`/mnt/host` 涓虹┖锛屽厛鐪?
`dmesg | grep 9p` 鍜屾ā鍧楃増鏈槸鍚︿笌鍐呮牳鍖归厤銆?

### 4.3 Android 绋冲畾鎬у璁★紙鎴嚦 2026-12-05锛?

鍘嗗彶闂鎸?宸蹭慨澶?鈫?浠嶅瓨鍦?璁板綍銆?*鏀瑰姩杩欎竴鑺傛椂璇峰悓鏃舵洿鏂?*锛屽畠鏄悗鏉ヤ汉閬垮厤閲嶅韪╁潙鐨勭涓€鎵嬭祫鏂欍€?

#### 宸蹭慨澶?

**鏃╂湡锛堥潤鎬佸璁￠樁娈碉級**

| 闂 | 淇 |
|---|---|
| `getCapabilities` 鐨?Java `String[]` 琚簭鍒楀寲鎴?`[Ljava.lang.String;@...` | `minimum.abis`/`reasons` 鏀圭敤 `JSArray` |
| boot 澶辫触鍚?`waitForExit` 鎶?`ERROR` 瑕嗙洊鎴?`CRASHED` | `prevState==ERROR` 鏃朵繚鐣?`ERROR` |
| `String.join` 鏄?API 26锛宮inSdk 24 涓?`NoSuchMethodError` | 鎵嬪啓 `joinArgs()` |
| `pb.start()` 寮傚父鍚?state 鍗″湪 `STARTING` | catch 鍚庡洖婊?`ERROR` |
| QEMU 鍚姩涓€€鍑烘椂 `readyLatch` 涓嶉噴鏀?| `waitForExit` 閲?`countDown()` |
| ready 鍚庢棤鏉′欢 `RUNNING`锛岃鐩?stop/宕╂簝 | 鍙湪 `STARTING` 涓旇繘绋嬪瓨娲绘椂缃?`RUNNING` |
| base64 闈炴硶杈撳叆鎶涘紓甯稿彲鑳藉穿 App | catch 鍚?reject `INVALID_ARGUMENT` |
| `restart()` 涓嶆牎楠屽弬鏁?| 涓?`start()` 鐩稿悓鏍￠獙 |
| `disk.img` 缂╁鎴柇 ext4 | 鍙厑璁稿闀?|
| exec 涓存椂鑴氭湰涓嶆竻鐞?| 鎵ц鍚?`rm -f` |
| shareDir 鍒涘缓澶辫触鏃犳劅鐭?| 鐩存帴 `IOException` |
| 缂?`proguard-rules.pro` | 琛ョ┖鏂囦欢 |

**2026-12-02 鈫?12-05锛堢湡鏈洪┍鍔級**

| 闂 | 淇鏂瑰紡 |
|---|---|
| 姣忎釜 socket chunk 鐙珛 UTF-8 瑙ｇ爜锛堜腑鏂?emoji 鍙?`锟絗锛?| 澧為噺 `CharsetDecoder` |
| ANSI 杩囨护鎸?chunk锛堝崐鎴浆涔夋紡鍑猴級 | 鏈夌姸鎬?`AnsiStreamFilter`锛?*JS 渚?*锛岃法 chunk锛涘師鐢熶笉鍐嶈繃婊わ級 |
| **Ctrl-C 涔嬪悗涓嬩竴娆?exec 姘镐箙瓒呮椂** | exec 鏀?9p 鏂囦欢閫氶亾锛坄req-<id>`/`out`/`err`/`code` + `/run/exec-agent.sh`锛夛紝涓?tty 褰诲簳瑙ｈ€?|
| exec 閲嶅彂瀵艰嚧鍛戒护鍙兘鎵ц澶氭 | 鏂囦欢閫氶亾鏃?BEGIN 鏍囪锛屼笉闇€瑕侀噸鍙?|
| exec 鍛戒护琛岃秴杩?guest 4KB 琛岀紦鍐?| 鍛戒护鍐欐垚鏂囦欢锛坄sh` 璇绘枃浠讹紝鏃犺闀块檺鍒讹級 |
| `stop()` 鐨?poweroff 琚墠鍙?exec 璇诲彇 | exec 涓嶅啀鍗犵敤缁堢 |
| interrupt 鍒ゅ畾绔炴€?| `execInFlightId` + `kill-<id>` 鏂囦欢 + 鍚屼竴鎶婇攣 |
| 瓒呮椂鍚庝唬鐞嗚鍫垫 | 瓒呮椂涔?kill 杩涚▼缁勶紝骞剁瓑浠ｇ悊鏀跺熬 |
| 瀹㈡埛鏈烘病缃戝崱锛坮am 妯″紡锛?| `virtio_mmio.ko` 鍔犲叆 `--background-modules` |
| DNS 瑙ｆ瀽瓒呮椂锛堝叕缃?DNS 鎺掑湪鍓嶉潰锛?| `resolv.conf` 鎶?`10.0.2.3` 鏀剧涓€浣?|
| exec 杈撳嚭鏃犱笂闄愶紙澶ц緭鍑?OOM锛?| 瀹夸富璇绘枃浠舵椂鎴柇鍒?8 MiB 骞堕檮鏍囪 |
| 澶ф `write()` 姘镐箙闃诲 ioWorker锛? MiB 瀹炴祴 >12s锛?| 涓撶敤鍐欑嚎绋?+ 瓒呮椂锛坵rite 5s / sendKey 2s / stop poweroff 3s锛夛紝瓒呮椂杩斿洖 `WRITE_PARTIAL`锛泂top 瓒呮椂鐩存帴寮烘潃 QEMU |
| `stop()` 鍚?exec 瑕佸共绛夋弧 30s 瓒呮椂 | 绛夊緟寰幆鍒?`state != RUNNING`锛岀珛鍗宠繑鍥?`aborted:true` |
| `forwardPorts` 閲岄噸澶嶅涓荤鍙ｆ病鍘婚噸 | 淇濈暀绗竴鏉″苟璁版棩蹇楋紙QEMU 绗簩鏉?hostfwd 浼氱粦涓嶄笂锛?|
| `write()` 涓嶈繑鍥炲啓鍏ュ瓧鑺傛暟 | 涓ょ閮借繑鍥?`{written}` |
| 瀹㈡埛鏈?rootfs 鑴氭湰鏇存柊鍚庯紝鑰?`disk.img` 涓嶄細鏇存柊 | 鏋勫缓鏃跺啓 `etc/capinux/rootfs-version`锛宐ootstrap 姣斿鍚?*鍙鐩?* `/init` + `/etc/capinux/*`锛堜笉鍔ㄧ敤鎴疯鐨勫寘锛?|
| `sendKey({repeat})` 鐨?sleep 鍗犱綇 ioWorker | 鐙珛 `keyWorker` 绾跨▼ |
| 鎺у埗鍙?socket 杩炰笉涓婃椂浠嶅共绛夋弧 `bootTimeout`锛?80s锛?| `startPumps` 鐩存帴鎶?`CONSOLE_UNAVAILABLE`锛宍start()` 鏀跺熬锛圗RROR + 鏉€杩涚▼锛夛紝绉掔骇鎶ラ敊 |

#### 浠嶅瓨鍦紙宸茶瘎浼帮紝褰卞搷鍙帴鍙楋級

| 闂 | 褰卞搷 | 澶囨敞 |
|---|---|---|
| `start()` 鍑嗗闃舵涓嶅彲鍙栨秷锛屾湡闂?`stop()` 鍙兘褰撲綔 no-op | 鐢ㄦ埛浠ヤ负鍋滀簡锛孷M 闅忓悗鍚姩 | 鍔?startRequested 妫€鏌ョ偣鏄悗缁紭鍖栨柟鍚?|
| 姣忎唬 start 鐨?socket/pump/latch 鏄叡浜瓧娈?| 鏃?waiter 鍙兘璇激鏂颁竴浠?| 闇€瑕?generation"闅旂锛屽睘閲嶆瀯绾ф敼鍔?|
| `stop()` 鐨?`poweroff` 浠嶅啓鍦?console 涓?| 鐢ㄦ埛姝ｅ湪杈撳叆鏃跺彲鑳借鎷煎埌鍗婅 | 瓒呮椂鍚庝細寮烘潃锛屽姛鑳戒笉鍙楀奖鍝?|
| `reset()` 涓嶇瓑 QEMU 瀹屽叏閫€鍑哄氨鍒犳枃浠?| 鐞嗚涓婂彲鑳芥暟鎹敊涔?| `stop(true)` 鍐呴儴宸茬瓑杩涚▼閫€鍑猴紝瀹為檯椋庨櫓浣?|
| exec 鍗曟绾?2.5s锛圱CG 璧疯繘绋?+ 9p 寰€杩旓級 | 棰戠箒璋冪敤鍋忔參 | 瑙?3.5 鐨勫欢杩熷垎鏋愶紱涓嶅缓璁负瀹冨洖鍒?鍐?tty"鐨勮€佽矾 |
| exec 渚濊禆 9p 鎸傝浇 | 鎸傝浇澶辫触鏃?exec 涓嶅彲鐢?| 鏈夋槑纭姤閿?`EXEC_AGENT_UNAVAILABLE` |
| exec 骞跺彂璇箟锛欰ndroid 鎺掗槦銆乮OS `BUSY` | 璺ㄥ钩鍙颁笉涓€鑷?| 瑙?3.5锛涗繚鎸佺幇鐘?|
| `getCapabilities().persistence` 鎭掍负 `"disk"` | 璇箟鏄?骞冲彴鏀寔纾佺洏鎸佷箙鍖? | 瀹為檯妯″紡鐪?`getStatus()`锛堣 4.5锛?|

### 4.4 娴嬭瘯鑼冨洿涓庨檺鍒讹紙閲嶈锛歺86_64 妯℃嫙鍣ㄨ窇涓嶄簡 Linux锛?

鎻掍欢鐨?Linux 杩愯鏃?*鍙湁 arm64 鏋勫缓**锛?

- Android 渚ф墦鍖呯殑鏄?`qemu-system-aarch64`锛坅rm64 鍘熺敓浜岃繘鍒讹級锛?
- 瀹㈡埛鏈哄唴鏍镐笌 rootfs 鍚屾牱鏄?**aarch64**锛圓lpine minirootfs锛夈€?

鍥犳锛?

| 鐜 | 鑳藉惁璺?Linux | 鑳芥祴浠€涔?|
|---|---|---|
| **arm64 鐪熸満**锛堢粷澶у鏁版墜鏈猴級 | 鉁?鍙互 | 鍏ㄩ儴鍔熻兘锛堝惎鍔?exec/娴佸紡缁堢/9p/apk/绔彛杞彂鈥︼級 |
| **x86_64 妯℃嫙鍣?*锛圥ixel_6 / API 36 绛夛紝Intel/AMD 瀹夸富锛?| 鉂?涓嶈 | 鎻掍欢鍔犺浇銆佸悇 API 鐨?*浼橀泤闄嶇骇**銆佺鍙ｈ浆鍙戣鍒欑鐞嗐€乣reset()` 绛?|
| arm64 瀹夸富涓婄殑 arm64 AVD锛堝 Apple Silicon锛?| 鉁?鐞嗚鍙互 | 涓庣湡鏈虹浉鍚岋紙鏈湪 CI 涓惎鐢級 |

**鍦?x86_64 妯℃嫙鍣ㄤ笂鐨勬纭鏈?*锛堜笉鏄?bug锛夛細

```ts
const caps = await Linux.getCapabilities();
// { supported: false,
//   minimum: { abis: ['arm64-v8a'] },
//   reasons: ['this device has no arm64-v8a ABI; the bundled QEMU emulator is arm64 only'] }

await Linux.start();   // 鉂?reject: UNSUPPORTED_DEVICE: arm64-v8a is required
await Linux.restart(); // 鉂?reject: UNSUPPORTED_DEVICE锛堝悓鏍锋湁瀹堝崼锛?
await Linux.exec({ command: 'echo hi' }); // 鉂?reject: VM_NOT_RUNNING
```

妯℃嫙鍣ㄤ笂浠嶇劧鍙敤锛堜笖搴斿綋姝ｅ父锛夌殑锛?

- `getCapabilities()` / `getStatus()` / `getInfo()` / `getShareDir()`锛?
- `setPortForward()` / `listPortForwards()` / `removePortForward()`锛堟湭鍚姩鏃跺彧瀛樿鍒欙紝`active:false`锛夛紱
- `stop()`锛堟湭鍚姩鏃剁洿鎺ヨ繑鍥炵姸鎬侊級涓?`reset()`锛堟竻鐞嗘枃浠躲€佷笉宕╂簝锛夈€?

鑷鏂规硶锛氱敤 `VITE_AUTOTEST_ONLY=emu` 鏋勫缓锛屽簲鐢ㄥ惎鍔ㄥ悗浼氳窇
`capacitor-linux` 鐨勯檷绾ф帰閽堬紝鎺у埗鍙拌緭鍑?`PLUGIN_EMU ...` 鑻ュ共琛岋紱
鐪熸満鍔熻兘楠屾敹鐢?`VITE_AUTOTEST_ONLY=final`锛屽帇鍔涙祴璇曠敤 `VITE_AUTOTEST_ONLY=stress`銆?

> 缁撹锛?*鍔熻兘楠岃瘉蹇呴』鍦?arm64 鐪熸満涓婂仛**锛泋86_64 妯℃嫙鍣ㄥ彧鐢ㄦ潵楠岃瘉
> "涓嶆敮鎸佹椂涓嶅穿婧冦€侀敊璇俊鎭竻妤?銆備笉瑕佸洜涓烘ā鎷熷櫒璧蜂笉鏉?Linux 灏辫涓烘彃浠舵湁闂銆?

---

### 4.5 宸茬煡闄愬埗锛堣瘎浼拌繃锛屽喅瀹氫笉淇級

杩欎簺涓嶆槸 bug锛屾槸鍒绘剰鐨勫彇鑸嶏紱鍒楀嚭鏉ュ厤寰楀悗鏉ヤ汉閲嶅鎺掓煡锛?

| 椤?| 骞冲彴 | 璇存槑 / 涓轰粈涔堜繚鐣?|
|---|---|---|
| 娌℃湁 `vmExited` 浜嬩欢 | iOS | iOS 鏄繘绋嬪唴妯℃嫙锛屾病鏈?VM 杩涚▼"鍙€€鍑猴紱shell 鎰忓閫€鍑洪€氳繃 `vmState: stopped` 浣撶幇锛坄vmExited` 鍙湁 Android 鏈夛級 |
| `getCapabilities().persistence` 鎭掍负 `"disk"` | Android | 瀹冭〃杈?杩欎釜骞冲彴**鏀寔**纾佺洏鎸佷箙鍖?锛涘綋鍓嶅疄闄呮ā寮忕湅 `getStatus().persistence` / `rootfsMode` |
| `getInfo()` 鏈夊皯閲忔枃浠?I/O 鍦?bridge 绾跨▼ | Android | 鍙槸 stat/闀垮害锛屽嚑鍗佹绉掞紱鏀规垚寮傛浼氱牬鍧?鍚屾杩斿洖淇℃伅"鐨?API 褰㈡€?|
| exec 鐨勫師濮嬭緭鍑哄湪瀹㈡埛鏈哄啓 `/tmp` | Android | ram 妯″紡涓?`/tmp` 鏄?tmpfs锛涜秴澶ц緭鍑轰細鍏堝湪瀹㈡埛鏈轰晶澶辫触锛圗NOSPC锛夛紝瀹夸富渚у彟鏈?8 MiB 璇诲彇涓婇檺淇濇姢 App |
| `write()` 瓒呮椂鍚庣殑鍓╀綑瀛楄妭 | 涓ょ | Android 鍦ㄥ悗鍙扮户缁啓瀹岋紱iOS 涓㈠純鍓╀綑骞舵姤 `WRITE_PARTIAL`銆備袱鑰呴兘浼?reject锛岃皟鐢ㄦ柟鎸夐渶閲嶅彂 |
| 绔彛杞彂鍙敮鎸?TCP | 涓ょ | UDP 闇€瑕佸崟鐙殑鏁版嵁鎶ヤ唬鐞嗭紝涓嶅湪褰撳墠 API 鑼冨洿锛坄setPortForward` 璇箟灏辨槸 TCP锛?|

> 鍏朵綑鍘嗗彶闂锛圓NSI 璺?chunk銆乁TF-8 璺?chunk銆乪xec 涓柇鍚庡崱姝汇€佸ぇ娈靛啓鍏ラ樆濉炪€?
> 绔彛杞彂閲嶅绔彛銆乮OS WebView 閲嶈浇涓㈣緭鍑虹瓑锛夐兘宸蹭慨澶嶏紝瑙?4.3 鐨?宸蹭慨澶?琛ㄣ€?

---

## 5. iOS 缁嗚妭

### 5.1 褰撳墠鑳藉姏

- boot锛歚capish_boot_sync()` 鎸?realfs銆?proc銆?dev/pts銆?mnt/host锛岀劧鍚?
  `become_first_process()` + `task_start(init)`锛?
- shell锛歚capish_shell_start()` 鍒涘缓 PTY + `/bin/sh -i`锛沗write/sendKey` 鍙敤锛?
- exec锛氭爣璁板崗璁紝鍛戒护缁撴灉浠?shell 杈撳嚭閲屽垏锛?
- share锛歳ealfs 鎸傝浇锛屽弻鍚戯紱
- ANSI锛歚src/utils.ts` 鐨?`AnsiStreamFilter` 璺?chunk 鏆傚瓨 CSI/OSC/0x1f/ESC锛圝S 鍗曠嚎绋嬶紝鏃犻渶閿侊級銆?

### 5.2 闄愬埗锛堝姟蹇呯湅锛?

- **闅旂 `none`**锛氬鎴锋満鐢ㄦ埛鎬佺▼搴忓穿婧冮€氬父鍙璇ヤ换鍔★紱浣?iSH `die()`/assert/
  鍐呮牳绾?panic 浼?abort 瀹夸富杩涚▼锛孉pp 涓€璧锋寕锛沢uest 鍚冩弧鍐呭瓨鍙兘琚?iOS jetsam 鏉€锛?
- **boot 涓€娆℃€?*锛氬凡 boot 鍚庝笉鑳芥崲/閲嶈В rootfs锛沗reset({deleteRootfs:true})` 琚嫆锛岄渶鏉€ App 閲嶅紑锛堟祦绋嬭 3.8锛夛紱
- **鏃?`vmExited` / `engineLog`**锛歩OS 鏈?`vmState`锛堜篃鍙疆璇?`getStatus()`锛夛紝浣嗘病鏈夌嫭绔?VM 杩涚▼閫€鍑?寮曟搸鏃ュ織浜嬩欢锛?
- **stderr 鍚堝苟**锛歚exec().stderr` 鎭掍负绌猴紱
- **exec 骞跺彂 BUSY**锛?
- **娌℃湁 lib-dynload**锛歚ssl/sqlite3/_struct` 绛?C 鎵╁睍涓嶅彲鐢紱`ios/requirements.txt`
  鍙€傚悎绾?Python 鍖咃紙褰撳墠鏄?`typing_extensions`锛夛紱
- **鏃犺澶囪妭鐐?0/15**锛歚/dev/null` 绛夌己澶憋紙iSH realfs + iOS 绂?mknod锛夛紱
- **rootfs 閲嶈浼氶噸鏂拌В鍖?*锛坄share/` 涓嶅彈褰卞搷锛夛紱
- **iOS 鐪熸満鏈洖褰?*锛氱洰鍓嶅彧鍦?iOS 妯℃嫙鍣紙CI 姣忔璺戯級瀹炴祴锛汚ndroid 渚у凡鍦?arm64 鐪熸満鍏ㄩ噺楠岃瘉銆?

### 5.3 iOS 娴嬭瘯

```bash
npm run verify:ios            # 闈欐€?wiring 妫€鏌?
VITE_AUTOTEST=1 npm run build # 鍏ㄩ噺 autotest 鏋勫缓
npx cap sync ios
xcodebuild ... -destination 'id=<UDID>' build
xcrun simctl install <UDID> App.app
xcrun simctl launch --console-pty <UDID> com.myapp.testionic
```

`PLUGIN_AUTOTEST_SUMMARY` / `PLUGIN_AUTOTEST_CHUNK` 杈撳嚭瀹屾暣缁撴灉锛涙湭绛惧悕妯℃嫙鍣ㄦ病鏈?
Keychain entitlement锛宻ecure-storage 浼氭爣璁?`skipped`锛岀湡鏈?姝ｅ父绛惧悕涓嶅彈褰卞搷銆?

---

## 6. 瀹㈡埛鏈洪噷鏈変粈涔?

- Alpine minirootfs锛坆usybox銆乤pk銆乵usl锛夛紱
- `/bin/sh`銆佸父瑙?busybox 宸ュ叿锛沗apk add` 鍙绾?Python/鍛戒护琛屽寘锛?
- Android锛歈EMU virt 鍐呮牳 + 9p锛沬OS锛歩SH 鍐呮牳 + realfs锛?
- 娌℃湁 systemd/ssh/鍥惧舰锛涜澶囪妭鐐瑰湪 iOS 涓婁笉瀹屾暣銆?

---

## 7. 娴嬭瘯涓庡洖褰?

| 鍛戒护 | 浣滅敤 |
|---|---|
| `npm run build:plugins` | 鏋勫缓鎵€鏈夋彃浠?`dist/` |
| `npm run verify:ios` | iOS 鎻掍欢 wiring/鏂规硶/鍖呮鏌?|
| `npm run audit:plugins` | 缁撴瀯銆乯sName銆佹柟娉曟暟銆侀檲鏃у紩鐢?|
| `npm run audit:errors` | 鍚屽悕鏂规硶涓ょ鐨勯敊璇爜鏄惁瀵归綈锛堥槻姝?Android/iOS 婕傜Щ锛?|
| `VITE_AUTOTEST=1 npm run build` | 鏋勫缓鍏ㄩ噺 autotest锛圓pp 鍚姩鑷姩璺戯級 |
| `VITE_AUTOTEST=1 VITE_AUTOTEST_ONLY=linux npm run build` | 鍙窇 Linux 鎺㈤拡 |

iOS 鍏ㄩ噺 autotest 褰撳墠缁撴灉锛歚ok:true`锛坰ecure-storage 鍦ㄦ湭绛惧悕妯℃嫙鍣ㄤ笂 skipped锛夈€?
Android 渚х幇鍦ㄦ湁鐪熸満鍥炲綊锛歚VITE_AUTOTEST_ONLY=final`锛堢患鍚堥獙鏀讹級銆乣=stress`锛堝帇鍔涳級銆?
`=disk`锛堟寔涔呯洏锛夈€乣=modes`锛坮am/disk 瀵圭収锛夈€乣=emu`锛坸86_64 闄嶇骇锛夊嚑绉嶆帰閽堬紝
缁撴灉鐪?`adb logcat -s Capacitor/Console:* | grep PLUGIN_FINAL`銆?

**褰掓。鍓嶆渶缁堝洖褰掞紙2026-12-05锛?*

| 绔?| 璺戠殑椤?| 缁撴灉 |
|---|---|---|
| Android 鐪熸満锛圧edmi K30S / API 29 / arm64锛?| `final`銆佸叏閲?autotest銆乣stress`銆乣disk`銆乣verify:android` smoke | 鍏ㄧ豢锛坄fileUrl` 鍏堢粡 `requestAllFilesAccess()` 鎺堜簣 legacy 瀛樺偍鏉冮檺鍚庨€氳繃锛?|
| Android 妯℃嫙鍣紙Pixel 6 / API 36 / x86_64锛?| 鍏ㄩ噺 autotest銆乣verify:android` smoke銆佽竟鐣屾帰閽?| 鍏ㄧ豢锛圠inux 鐩稿叧鎸夎璁?`UNSUPPORTED_DEVICE` 闄嶇骇锛?|
| CI锛坕OS 妯℃嫙鍣級 | 缂栬瘧 + `linux` 鎺㈤拡 + 绔彛杞彂鏁版嵁闈?| `PLUGIN_CHECKS` 鍏?true銆乣ok:true`銆乣port forward data plane OK` |

> 杈圭晫鎺㈤拡瑕嗙洊锛氶潪娉曞弬鏁般€侀噸澶?start/stop銆佺己澶辨枃浠讹紙`NOT_FOUND`/`IS_A_DIRECTORY`锛夈€?
> Python 浼氳瘽涓嶅瓨鍦紙`SESSION_NOT_FOUND`锛夈€佽秴澶у€笺€佽秴鏃舵仮澶嶃€丆++ 鍘熺敓鍐呭瓨銆佸瓨鍌ㄦ潈闄愮敵璇枫€?

---

### 7.1 Android 缃戠粶锛?026-12-02 淇锛岀湡鏈洪獙璇侊級

**鐥囩姸**锛氬鎴锋満閲?`apk add` 鎶?`DNS: transient error`锛宍nslookup` 鎶?
`Network unreachable`锛沗listPortForwards()` 鏄剧ず `active:true` 浣嗘暟鎹潰涓嶉€氥€?

**鏍瑰洜**锛堜袱灞傦級锛?

1. QEMU 缁欑殑鏄?**virtio-mmio** 缃戝崱锛岃€?`virtio_mmio.ko` 鍘熷厛鍙湪
   `--disk-modules` 閲岋紙纾佺洏妯″紡鎵嶅姞杞斤級銆?*ram 妯″紡**涓嬫病鏈夐┍鍔?鈫?瀹㈡埛鏈哄彧鏈?`lo`锛?
   娌℃湁 `10.0.2.15`銆佹病鏈夐粯璁よ矾鐢?鈫?DNS 涓庣鍙ｈ浆鍙戝叏閮ㄥけ鏁堛€?
   淇硶锛歚fetch-linux-runtime.py` 鐨?`--background-modules` 杩囨护鍔犱笂 `virtio_mmio`锛?
   浠讳綍妯″紡鍚姩閮戒細 insmod銆?
2. `resolv.conf` 閲屾妸鍏綉 DNS 鏀惧湪鍓嶉潰銆俀EMU SLIRP 鐨?DNS 浠ｇ悊鍥哄畾鏄?**10.0.2.3**锛?
   1.1.1.1 璧?SLIRP 鐨?UDP 53 甯歌涓紝busybox 瑙ｆ瀽鍣ㄤ細閫愪釜绛夎秴鏃躲€?
   淇硶锛歚scripts/vm/init.sh` 鍐欐垚
   `nameserver 10.0.2.3` 鈫?`1.1.1.1` 鈫?`8.8.8.8`锛屽苟鍔?`options timeout:1 attempts:1`銆?

**鐪熸満楠岃瘉**锛圥ixel/Redmi 鍧囬€傜敤锛夛細

```sh
# 瀹㈡埛鏈虹綉缁?
adb -s <serial> shell am start -n com.myapp.testionic/.MainActivity
# App 閲岃窇涓€娆?Linux 鎺㈤拡锛屾垨鐩存帴鐪嬪鎴锋満杈撳嚭锛?
#   ip -o addr   -> 2: eth0 inet 10.0.2.15/24
#   ip route     -> default via 10.0.2.2 dev eth0
#   apk update   -> OK: 27450 distinct packages available

# 绔彛杞彂鏁版嵁闈紙杩欐潯鏈€鍏抽敭锛歐ebView 閲?fetch 浼氳娣峰悎鍐呭鎷︼紝蹇呴』浠庣數鑴戜晶楠岋級
adb -s <serial> forward tcp:28080 tcp:28080
curl -s http://127.0.0.1:28080/      # -> PORT_FWD_OK
adb -s <serial> forward --remove tcp:28080
```

> **涓轰粈涔?WebView 閲?`fetch('http://127.0.0.1:28080')` 浼氬け璐?*锛欳apacitor 椤甸潰鍦?
> `https://localhost`锛屽悜 `http://` 鍙戣姹傚睘浜庢贩鍚堝唴瀹癸紝浼氳 WebView 鎷︽帀
> 锛坄network_security_config` 鍙В鍐虫槑鏂囦紶杈撶瓥鐣ワ紝涓嶇娣峰悎鍐呭锛夈€?
> 闇€瑕侀獙璇佹垨浣跨敤绔彛杞彂鏃讹紝鐢?*鐢佃剳渚?*锛坄adb forward` + `curl`锛夈€?
> 鎴栧涓诲師鐢?HTTP锛屼笉瑕佺敤椤甸潰閲岀殑 `fetch`銆?

## 8. 宸茬煡闄愬埗锛堣法骞冲彴锛?

| 闄愬埗 | 璇存槑 |
|---|---|
| Web 涓嶆敮鎸?| `UNSUPPORTED_PLATFORM` |
| Android 鍙敮鎸?arm64-v8a / API 24+ | 32 浣嶈澶囥€亁86_64 妯℃嫙鍣ㄩ兘鐢ㄤ笉浜嗭紙瑙?4.4锛?|
| iOS 鐪熸満鏈洖褰?| CI 姣忔鍦ㄦā鎷熷櫒涓婅窇瀹屾暣鎺㈤拡锛涚湡鏈洪渶瑕?macOS + 璁惧 |
| iOS 寮曟搸鏄缂栬瘧浜岃繘鍒?| `ios/CapISH.xcframework` 宸插叆搴擄紙GPLv3锛夛紱鍗囩骇/鏀?C 鎵嶉渶閲嶅缓锛岃 `ios/PREBUILT.md` |
| iOS 绔彛杞彂鍙敮鎸?TCP + loopback | 瀹夸富 `127.0.0.1`锛沢uest 鏈嶅姟瑕佺洃鍚?`127.0.0.1`/`0.0.0.0` |
| iOS 绔彛杞彂鍙兘琚悗鍙版寕璧?| 鍒囧悗鍙?Safari 妯℃嫙鍣ㄤ細鏆傚仠 listener锛涚敤 mac 鐨?curl/Safari 娴?|
| iOS 鏃犵嫭绔嬭繘绋嬮殧绂?| 鍐呮牳绾у穿婧冧細甯﹁蛋 App |
| iOS 宸?boot 鍚庝笉鑳芥崲 rootfs | 闇€瑕侀噸鍚?App锛坄RESTART_APP_REQUIRED`锛?|
| iOS 鏃?`lib-dynload` | C 鎵╁睍锛坰sl/sqlite3 绛夛級鍦?iOS 涓婁笉鍙敤 |
| Android 鏈夊皯閲忓凡璇勪及鐨勯仐鐣欓」 | 瑙?4.3 鐨?浠嶅瓨鍦?琛?|
| Python C 鎵╁睍 | Android 鏋勫缓鏈熷彲瑁咃紱iOS 闇€瀹夸富 Run Script |

## 9. 鎺掗敊

### iOS 鎻掍欢鍏ㄩ儴 `not implemented`

`npx cap copy ios` 涓嶄細鐢熸垚 `packageClassList`锛涙敼鐢?`npx cap sync ios`銆?

### iOS `ROOTFS_MISSING`

`ios/Sources/LinuxPlugin/Resources/rootfs.tar` 涓嶅瓨鍦紝鎴?SPM 娌℃妸瀹冩墦杩?bundle銆?
閲嶆柊涓嬭浇骞?`npx cap sync ios`銆?

### iOS `BOOT_TIMEOUT` / `RESTART_APP_REQUIRED`

boot 鏄繘绋嬬骇涓€娆℃€х殑锛涗笂娆?boot 澶辫触鎴栧凡 boot 鍚庢崲 rootfs锛屽彧鑳芥潃 App 閲嶅紑銆?

### iOS `MISSING_ENTITLEMENT`锛圫ecureStorage锛?

鏈鍚嶆ā鎷熷櫒娌℃湁 `keychain-access-groups`锛涚湡鏈?姝ｅ父绛惧悕 App 涓嶅彈褰卞搷銆?

### Android `/mnt/host` 涓虹┖

瀹㈡埛鏈洪噷 `mount | grep 9p`锛涙病鏈夋寕杞藉氨妫€鏌?9p 妯″潡涓庡唴鏍哥増鏈槸鍚﹀尮閰嶃€?

### Android 鍚姩澶辫触

鐪?`adb logcat -s CapacitorLinux`锛沗getInfo().runtimeError` 浼氭彁绀烘槸鍚﹁窇杩?
`fetch-linux-runtime.py` / `extractNativeLibs`銆?

---

## 10. 缁存姢鍦板浘

> 杩欎竴鑺傛槸缁?*鍚庢潵鐨勪汉鍜?AI** 鐪嬬殑锛氬厛璁叉瘡涓枃浠惰礋璐ｄ粈涔堬紝鍐嶈鍑犳潯"鏀逛唬鐮佹椂涓嶈兘鐮村潖鐨?
> 涓嶅彉閲?锛屾渶鍚庣粰"鎯虫敼 X 灏辨敼鍝噷"鐨勭储寮曘€傝瀹岃繖涓€鑺傚啀鍔ㄤ唬鐮侊紝鑳界渷鎺夊ぇ閲忚瘯閿欍€?

### 10.1 鐩綍缁撴瀯

```
plugins/capacitor-linux/
鈹溾攢 src/                     # TypeScript 鍏叡 API锛坉efinitions.ts 鏄敮涓€濂戠害锛?
鈹? 鈹溾攢 definitions.ts        # 鎵€鏈夌被鍨?+ 鏂规硶绛惧悕 + 浜嬩欢绛惧悕锛堟敼 API 浠庤繖閲屽紑濮嬶級
鈹? 鈹溾攢 index.ts              # 鍙仛 registerPlugin锛涗簨浠?鏂规硶閮界洿鎺ヨ蛋 Capacitor 妗?
鈹? 鈹溾攢 utils.ts              # 鐙珛瀛愯矾寰勶紙capacitor-linux/utils锛夛細ansiStrip + AnsiStreamFilter
鈹? 鈹溾攢 web.ts                # 娴忚鍣ㄥ厹搴曪細getCapabilities/getStatus 杩斿洖缁撴瀯锛屽叾浣欐姏閿?
鈹? 鈹斺攢 keys.ts               # 閿悕娓呭崟锛堢粰 UI 鐢紱鐪熷疄鏄犲皠鍦ㄥ師鐢?keyBytes()锛?
鈹溾攢 android/                 # Android 鍘熺敓锛圝ava锛屾棤 NDK 浠ｇ爜锛?
鈹? 鈹斺攢 src/main/java/capacitorlinux/{LinuxPlugin,LinuxVm}.java
鈹溾攢 ios/                     # iOS 鍘熺敓锛圫wift锛? 棰勭紪璇?iSH 寮曟搸
鈹? 鈹溾攢 Sources/LinuxPlugin/{LinuxPlugin,PortForwarder}.swift
鈹? 鈹溾攢 Sources/CapISHBridge/ # Swift 鈫?C 鐨勬ˉ锛堟棤寮曟搸鏃舵槸妗╋級
鈹? 鈹溾攢 CapISH.xcframework    # 棰勭紪璇?iSH-ARM64锛堝凡鍏ュ簱锛孏PLv3锛?
鈹? 鈹斺攢 ish-headers/          # 缂栬瘧妗ユ帴灞傜敤鐨勫ご鏂囦欢
鈹溾攢 scripts/
鈹? 鈹溾攢 fetch-linux-runtime.py   # Android 杩愯鏃讹細涓嬭浇 Alpine/QEMU銆佺敓鎴?runtime/
鈹? 鈹溾攢 build-initramfs.py       # 鎶?minirootfs + 瀹㈡埛鏈鸿剼鏈墦鎴?cpio.gz / tar.gz
鈹? 鈹溾攢 cpio-lint.py             # 鏍￠獙 initramfs 鏉＄洰锛堝唴鏍镐細闈欓粯涓㈠潖鏉＄洰锛?
鈹? 鈹溾攢 fetch-ish-ios-runtime.sh # 閲嶅缓 iOS 寮曟搸锛堜粎鍦ㄥ崌绾?鏀?C 鏃堕渶瑕侊級
鈹? 鈹溾攢 dev-ios-local.sh         # macOS 鏈満涓€閿瀯寤?+ 妯℃嫙鍣ㄨ窇 autotest
鈹? 鈹溾攢 patches/                 # iSH 琛ヤ竵锛堝崌绾?iSH 鏃跺彲鑳借閲嶅仛锛?
鈹? 鈹斺攢 vm/                      # 鈽?瀹㈡埛鏈洪噷鐪熸璺戠殑鑴氭湰锛堣 10.4锛?
鈹溾攢 runtime/                  # Android 杩愯鏃朵骇鐗╋紙gitignore锛宖etch 鐢熸垚锛?
鈹溾攢 runtime.lock.json         # 涓婃父鐗堟湰 + sha256 鐨勫敮涓€鏉ユ簮锛堝崌绾у彧鏀硅繖閲岋級
鈹溾攢 README.md锛堟湰鏂囷級/ HANDOFF.md锛堝巻鍙插喅绛栦笌鍧戯級/ ISH-IOS.md锛坕SH 缁嗚妭锛?
```

### 10.2 Android 浠ｇ爜

| 鏂囦欢 | 鑱岃矗 | 瑙勬ā |
|---|---|---|
| `LinuxPlugin.java` | Capacitor 闂ㄩ潰锛氬弬鏁版牎楠屻€佺嚎绋嬭皟搴︺€佷簨浠惰浆鍙戯紙`consoleOutput` 鍘熸牱銆乣vmState`/`vmExited`/`engineLog`锛夈€乣sendKey` 閿〃 | ~540 琛?|
| `LinuxVm.java` | 鏍稿績锛歈EMU 杩涚▼涓庡弬鏁般€佷覆鍙?pump銆佺姸鎬佹満銆乪xec 鏂囦欢閫氶亾銆?p銆佺鍙ｈ浆鍙戙€佺鐩?ram 妯″紡銆佽繍琛屾椂瑙ｅ寘 | ~1950 琛?|

#### 绾跨▼妯″瀷锛?*鏀瑰姩鍓嶅繀璇?*锛?

| 绾跨▼ | 璋佸垱寤?| 骞蹭粈涔?| 娉ㄦ剰 |
|---|---|---|---|
| `worker`锛堝崟绾跨▼锛?| `LinuxVm` | `start` / `restart` / `reset` / `exec` / `setApkMirror` 杩欎簺"閲?鎿嶄綔 | 鍚屼竴鏃跺埢鍙湁涓€涓紝澶╃劧閬垮厤骞跺彂 start |
| `ioWorker`锛堝崟绾跨▼锛?| `LinuxVm` | `stop`銆乣write`銆佺鍙ｈ浆鍙戠浉鍏?| 涓嶈兘鍦ㄩ噷闈㈠仛闀块樆濉烇紙鍘嗗彶涓婂ぇ娈靛啓鍏ユ妸瀹冨崱姝昏繃锛?|
| `keyWorker`锛堝崟绾跨▼锛?| `LinuxPlugin` | `sendKey` 鐨?repeat 寰幆锛堜腑闂存湁 sleep锛?| 鐙珛鍑烘潵閬垮厤鎷栨參 ioWorker |
| `consoleWriter`锛堝崟绾跨▼锛屾湁鐣岄槦鍒?4锛?| `LinuxVm` | 鐪熸寰€鎺у埗鍙?socket 鍐欏瓧鑺?| 鍐欐槸闃诲鐨勶紝瓒呮椂鍚庤繑鍥?false锛堣皟鐢ㄦ柟鎶?`WRITE_PARTIAL`锛?|
| `caphinux-console` / `caphinux-ttyS1` | `LinuxVm` | pump 涓插彛 socket 鈫?瑙ｇ爜 鈫?浜嬩欢/exec 缂撳啿 | UTF-8 澧為噺瑙ｇ爜锛岃法 chunk 淇濈暀鍗婁釜瀛楃 |
| `caphinux-wait` | `LinuxVm` | `Process.waitFor()` 鏀跺熬锛氱姸鎬併€乣readyLatch`銆乣vmExited` | 蹇呴』淇濊瘉涓€瀹?countDown锛屽惁鍒?start 浼氱瓑婊¤秴鏃?|
| QEMU 瀛愯繘绋?| 绯荤粺 | 瀹㈡埛鏈?| 宕╂簝鍙奖鍝嶅畠鑷繁锛圓pp 闅旂锛?|

#### 鍏抽敭涓嶅彉閲?

1. **QEMU 鍙傛暟鍙湪 `LinuxVm.buildCommand()` 閲屾嫾**銆傚姞鍙傛暟鏃跺悓鏃剁湅 `runtime.lock.json` 鐨?
   `alpine.modules`锛氬唴鏍镐笌妯″潡蹇呴』鏉ヨ嚜鍚屼竴涓?Alpine 鍖呫€?
2. **鎺у埗鍙?= `/dev/ttyAMA0`**锛堢敤鎴风粓绔級锛沗exec()` **涓嶈蛋 tty**锛岃蛋 9p 鏂囦欢閫氶亾
   锛坄shareDir/.capinux-exec/req-<id>` 鈫?瀹㈡埛鏈?`/run/exec-agent.sh` 鈫?`out/err/code-<id>`锛夈€?
   杩欏氨鏄?Ctrl-C 涔嬪悗涓嬩竴娆?exec 涓嶅啀鍗℃"鐨勬牴鍥犱慨澶嶏紝涓嶈閫€鍥炲埌鍐?tty銆?
3. **鐘舵€佹満**锛歚STOPPED 鈫?STARTING 鈫?RUNNING 鈫?STOPPING 鈫?STOPPED`锛堝紓甯告椂 `ERROR`/`CRASHED`锛夈€?
   `setState()` 閲屽彂 `vmState`锛沗waitForExit()` 璐熻矗 `readyLatch.countDown()`銆?
4. **绔彛杞彂**锛氬惎鍔ㄦ椂鎶婅鍒欐嫾杩?`netDevSpec()` 鐨?`hostfwd`锛涜繍琛屼腑澧炲垹璧?QEMU monitor
   锛坄monitorForwardAdd/Remove`锛夈€傛墍鏈?`portForwards` 璁块棶閮藉湪 `portForwardLock` 鍐呫€?
5. **纾佺洏妯″紡**锛歚disk.img` 鍙厑璁稿彉澶э紱rootfs 鑴氭湰鐗堟湰鎴?`etc/capinux/rootfs-version`
   鐢ㄦ潵缁欒€佺鐩樺仛"鍙洿鏂版彃浠惰剼鏈?鐨勭儹淇紙瑙?`init-bootstrap.sh`锛夈€?
6. **ANSI 杩囨护涓嶅湪鎻掍欢閲?*锛氬師鐢熷彧涓婃姤鍘熷瀛楄妭锛沗src/utils.ts` 鎻愪緵鍙€夌殑 `ansiStrip` /
   `AnsiStreamFilter`锛岀敱璋冪敤鏂瑰喅瀹氭槸鍚︿娇鐢ㄣ€備笉瑕佸湪鍘熺敓鎴栦簨浠跺眰鍔犲洖杩囨护鈥斺€斿惁鍒?xterm.js
   鎷夸笉鍒伴鑹?鍏夋爣/鍏ㄥ睆绋嬪簭杈撳嚭銆?

#### 鎯虫敼 X 鈫?鏀瑰摢閲?

| 鎯冲仛鐨勪簨 | 鏀瑰摢閲?|
|---|---|
| 鍔犱竴涓?API | `definitions.ts`锛堢鍚嶏級鈫?`LinuxPlugin.java`锛堝疄鐜帮級鈫?`web.ts`锛堝厹搴曪級鈫?`verify:ios` 浼氭鏌?iOS 鏄惁涔熷疄鐜?|
| 鏀?QEMU 鍙傛暟/鍔犳柊璁惧 | `LinuxVm.buildCommand()`锛涘悓姝ユ洿鏂?`runtime.lock.json` 鐨勬ā鍧楀垪琛?|
| 鏀?exec 鍗忚/鎬ц兘 | `LinuxVm.exec()` + `scripts/vm/init.sh` 閲岀殑 `exec-agent` + `README 3.5` |
| 鏀圭粓绔涓猴紙鍥炴樉/淇″彿锛?| `LinuxVm.write()/keyBytes()`銆乣scripts/vm/init.sh` 鐨?shell 寰幆 |
| 鏀圭鍙ｈ浆鍙?| `LinuxVm` 鐨?`netDevSpec/monitorForward*` + `setPortForward*` |
| 鏀圭鐩?鎸佷箙鍖?| `LinuxVm.ensureDisk()`銆乣scripts/vm/init-bootstrap.sh`銆乣init.sh` 鐨?persist 娈?|
| 鏀?apk 婧?| `scripts/vm/apply-mirror.sh` + `LinuxVm.setApkMirror()` |
| 鏀?ANSI 瑙勫垯 | `src/utils.ts`锛坄ansiStrip` / `AnsiStreamFilter`锛涘彧褰卞搷涓诲姩浣跨敤瀹冪殑璋冪敤鏂癸級 |

### 10.3 iOS 浠ｇ爜

| 鏂囦欢 | 鑱岃矗 |
|---|---|
| `LinuxPlugin.swift` | 闂ㄩ潰 + 鐢熷懡鍛ㄦ湡 + `write/sendKey` + `exec` 鏍囪鍗忚 + `ShellSink`/`ExecCollector` + 绔彛杞彂璋冨害 + apk 婧愶紱`consoleOutput` 鍘熸牱涓婃姤锛堜笉杩囨护锛?|
| `PortForwarder.swift` | 鍗曚釜 TCP 浠ｇ悊锛坄NWListener` + 鍙屽悜 pump锛屽甫鑳屽帇锛?|
| `Sources/CapISHBridge` | Swift 鈫?C 鐨勮竟鐣岋紙`capish_*` 鍑芥暟锛夛紱鏃犲紩鎿庢椂鏄々锛屼繚璇佽兘缂栬瘧 |

鍏抽敭涓嶅彉閲忥細

1. **boot 鏄繘绋嬬骇涓€娆℃€х殑**锛歚mount_root`/`become_first_process` 涓嶈兘鍋氱浜屾銆?
   `stop()/restart()` 鍙噸鍚父椹?shell锛涙崲 rootfs / `reset({deleteRootfs:true})` 闇€瑕侀噸鍚?App銆?
2. **`state` 鏄攣淇濇姢鐨勮绠楀睘鎬?*锛歴etter 閲屽彂 `vmState`锛沗getStatus()` 鍙戠幇 shell pid<=0 浼氱疆
   `stopped`锛堝洜姝?UI 鑳芥敹鍒版浜￠€氱煡锛夈€備笉瑕佸湪鍒鐩存帴鏀?`stateValue`銆?
3. **绔彛杞彂鍏ㄥ湪 `forwardQueue`锛堜覆琛岋級涓?*锛歚NWListener.start()`锛堢瓑 `.ready`锛夊拰
   `stop()`锛堢瓑 `.cancelled`锛変細闃诲锛屼笉鑳界暀鍦ㄤ富绾跨▼锛沗forwardRules/forwarders` 鐢?
   `forwardLock` 淇濇姢锛宍statusPayload()` 璇诲揩鐓с€傚洖缁撴灉缁熶竴 `resolveOnMain/rejectOnMain`銆?
4. **`exec` 璺戝湪瀛?shell**锛歚( command )` 鑰屼笉鏄?`{ command }`锛屽惁鍒?`exec('exit')` 浼氭潃鎺夊父椹?shell銆?
5. **鍏变韩鐩綍鏄?realfs 鎸傝浇**锛歚<Documents>/linuxvm/share` 鈫?`/mnt/host`锛屽弻鍚戝疄鏃躲€?

### 10.4 瀹㈡埛鏈鸿剼鏈紙`scripts/vm/`锛夋墽琛屾祦绋?

Android 鐨?initramfs 閲?`/init` 鏈変袱涓鑹诧細

```
ram  妯″紡锛? /init (init-bootstrap.sh)
               鈹斺攢 cmdline 閲?capinux.rootfs=ram 鈫?鐩存帴 exec /etc/capinux/init-root.sh
                  锛坕nit.sh锛氬姞杞藉悗鍙版ā鍧?鈫?鍓嶅彴 shell + exec-agent + 缃戠粶 + 9p锛?

disk 妯″紡锛? /init (init-bootstrap.sh)
               鈹溾攢 鍔犺浇 disk 妯″潡锛坴irtio_blk/ext4锛?
               鈹溾攢 鎸?/dev/vda锛涚┖鐩樺垯 mkfs.ext4 + 瑙ｅ寘 /dev/vdb锛坮ootfs.tar锛?
               鈹溾攢 姣斿 etc/capinux/rootfs-version 鈫?涓嶄竴鑷村彧瑕嗙洊 /init + /etc/capinux/*
               鈹斺攢 switch_root /mnt 鈫?纾佺洏閲岀殑 /init (init.sh)
```

| 鑴氭湰 | 浣滅敤 | 娉ㄦ剰 |
|---|---|---|
| `init.sh` | 杩愯鏃?init锛氬墠鍙颁氦浜?shell锛坄setsid -c sh -l`锛? 鐪嬮棬鐙椼€佸悗鍙板姞杞芥ā鍧椼€佺綉缁?DNS銆?p銆乪xec-agent銆乤pk 婧?| shell 蹇呴』 `set +m`锛堟棤浣滀笟鎺у埗锛夛紝鍚﹀垯 Ctrl-C 浼氱暀涓嬪潖鐨勫墠鍙拌繘绋嬬粍 |
| `init-bootstrap.sh` | 浠呯鐩樻ā寮忥細绛?`/dev/vda`銆乵kfs銆佽В鍖呫€佺増鏈埑銆乣switch_root` | 瑙ｅ寘/鐗堟湰鎴冲け璐ヨ鎵撴棩蹇楀苟 `exec sh`锛堝埆闈欓粯锛?|
| `apply-mirror.sh` | 鎶婂涓?`.capinux-mirror` 搴旂敤鎴?`/etc/apk/repositories`锛堟敮鎸?base URL 鎴栧畬鏁村琛岋級 | 9p 鎸傝浇鍚庢墠璋冪敤 |
| `udhcpc.sh` | DHCP 瀹㈡埛绔挬瀛愶細鍐?IP/璺敱/DNS | 鍙湪娌℃嬁鍒?10.0.2.x 鏃舵墠浼氳窇 |
| `capish-boot-ios.c` / `capish-shell-ios.c` / `capish-rootfs-ios.c` | iOS 鐨?boot / PTY shell / rootfs 瑙ｅ寘 | 鏀瑰姩瑕侀噸寤?xcframework锛堣 11.4锛?|

### 10.5 鏋勫缓鏈熻剼鏈?

| 鑴氭湰 | 浣滅敤 | 浣曟椂璺?|
|---|---|---|
| `fetch-linux-runtime.py` | 涓嬭浇 Alpine minirootfs/kernel/妯″潡 + Termux QEMU锛岃В鍖呫€佽鍓€佺敓鎴?`runtime/` 涓?`manifest.json` | clone 鍚?/ 鍗囩骇鐗堟湰鍚?|
| `build-initramfs.py` | 鎶?minirootfs + `scripts/vm/*` 鎵撴垚 `rootfs.cpio` 涓?`rootfs.tar`锛堝惈鐗堟湰鎴炽€侀粯璁?apk 婧愶級 | 鐢?fetch 鑴氭湰璋冪敤锛涙敼瀹㈡埛鏈鸿剼鏈悗蹇呴』閲嶈窇 |
| `cpio-lint.py` | 妫€鏌?cpio 鏉＄洰锛堝唴鏍镐細闈欓粯涓㈠純涓嶅悎瑙勬潯鐩級 | 鐢?fetch 鑴氭湰璋冪敤 |
| `fetch-ish-ios-runtime.sh` | 鎷?iSH 婧愮爜銆佹墦琛ヤ竵銆佺紪璇戙€佺敓鎴?`CapISH.xcframework` | 鍗囩骇 iSH / 鏀?C 鏃?|
| `dev-ios-local.sh` | macOS 涓€閿瀯寤?+ 妯℃嫙鍣ㄨ窇 autotest | 鏈満 iOS 璋冭瘯 |

### 10.6 Android 娴嬭瘯鎺㈤拡锛坄src/views/PluginTestView.vue`锛?

| `VITE_AUTOTEST_ONLY=` | 鍐呭 |
|---|---|
| `final` | 缁煎悎楠屾敹锛氱姸鎬?鑳藉姏銆佸惎鍔ㄣ€乁TF-8銆丄NSI 璺?chunk銆佹寜閿瓧鑺傘€乤pk add銆佺鍙ｈ浆鍙戙€佷腑鏂€乻top-during-exec銆佸ぇ杈撳嚭鎴柇 |
| `stress` | 鍘嬪姏锛?0 杩炲彂 exec銆侀€€鍑虹爜銆乻tderr 鍒嗙銆?08KB 杈撳嚭銆? 杩炰腑鏂€佸苟鍙戙€佽秴鏃舵仮澶?|
| `disk` | 鎸佷箙鐩樻ā寮忓叏閲忥紙鍚€佺鐩樿剼鏈儹淇獙璇侊級 |
| `modes` | ram / disk 涓ょ妯″紡瀵圭収 |
| `emu` | x86_64 妯℃嫙鍣ㄩ檷绾ц矾寰?|
| `linux` | iOS CI 鐢ㄧ殑绮剧畝鎺㈤拡锛堝惈 mirror/persist/modes/vmState/bulkWrite/interrupt锛?|

> 鎺㈤拡妯″紡浼樺厛鍙栫幆澧冨彉閲?`VITE_AUTOTEST_ONLY`锛涙病璁炬椂鎵嶈 `assets/autotest-mode.txt`
> 锛堟柟渚夸笉閲嶇紪 web 灏卞垏妯″紡锛夈€?

### 10.7 鏀瑰姩妫€鏌ユ竻鍗?

1. 鏀?API锛歚definitions.ts` + 涓ょ鍘熺敓 + `web.ts`锛岀劧鍚?`npm run verify:ios`銆乣npx tsc --noEmit`锛?
2. 鏀瑰鎴锋満鑴氭湰锛坄scripts/vm/*`锛夛細蹇呴』閲嶈窇 `fetch-linux-runtime.py`锛堜細閲嶆柊鎵?initramfs锛夛紝
   鍚﹀垯 APK 閲岃繕鏄棫鑴氭湰锛?
3. 鐪熸満鍥炲綊锛歚VITE_AUTOTEST_ONLY=final`锛堢害 5 鍒嗛挓锛屽惈 9MB 澶ц緭鍑洪偅涓€姝ワ級锛?
4. 鎸佷箙鐩樺洖褰掞細`=disk`锛堜細楠岃瘉"鑰佺鐩樼儹淇?锛夛紱
5. 鍘嬪姏鍥炲綊锛歚=stress`锛?
6. iOS锛歱ush 瑙﹀彂 CI锛坄.github/workflows/ios.yml`锛夛紝鐪?`PLUGIN_CHECKS` 鍏?true銆?

---

## 11. 鍗囩骇 Linux / QEMU / iSH

鍗囩骇涓嶆槸鈥滄敼涓€涓増鏈彿鈥濊繖涔堢畝鍗曪細Android 鐨勫唴鏍稿拰妯″潡蹇呴』鏉ヨ嚜鍚屼竴涓?Alpine 鍖咃紝
QEMU 渚濊禆 Termux 鐨勫簱闂寘锛宨OS 鐨?rootfs/寮曟搸蹇呴』鍜?iSH 鐨?ABI 瀵瑰緱涓娿€備笅闈㈡寜椤哄簭鍋氥€?

### 11.1 褰撳墠閿佸畾鐗堟湰

| 缁勪欢 | 褰撳墠 | 閿佸畾浣嶇疆 |
|---|---|---|
| Alpine | 3.25.0 | `runtime.lock.json 鈫?alpine.version` |
| Linux kernel | 7.3.8-r0锛坮elease `7.3.8-0-virt`锛?| `runtime.lock.json 鈫?alpine.kernel` |
| Alpine minirootfs | 3.25.0 aarch64 | `runtime.lock.json 鈫?alpine.artifacts.minirootfs`锛沬OS 鐢ㄧ殑鏄剼鏈敓鎴愮殑 `Resources/rootfs.tar` |
| Android QEMU | 1:11.1.4锛圱ermux `qemu-system-aarch64-headless`锛?| `runtime.lock.json 鈫?qemu` |
| iOS 寮曟搸 | 棰勭紪璇?CI 鏋勫缓 `OpenMinis/ish-arm64` `c5c264d`锛?026-12-12锛孹code 16.4锛?*宸插叆搴?*锛?| `ios/CapISH.xcframework` + `ios/ish-headers`锛涢噸寤鸿剼鏈?`scripts/fetch-ish-ios-runtime.sh`锛岃 `ios/PREBUILT.md` |

### 11.2 鍗囩骇 Alpine / Linux kernel锛圓ndroid + iOS rootfs锛?

Alpine 鐨?`linux-virt` 鍖呬竴鍗囩骇锛屾棫鐗堟湰鍖呬細浠?main 浠撳簱娑堝け锛屾墍浠?`sha256` 鏍￠獙澶辫触閫氬父灏辨槸
鍦ㄦ彁閱掍綘鏇存柊 lock銆?*鍐呮牳妯″潡琚祵鍦?initramfs 閲?*锛屾墍浠?kernel 鍜?rootfs 蹇呴』涓€璧烽噸寤猴紝
杩欎篃鏄?`--components alpine` 鍚屾椂鍖呭惈涓よ€呯殑鍘熷洜銆?

**缁勪欢鍖栨洿鏂帮紙2026-12 璧凤級**锛?

```bash
python3 scripts/fetch-linux-runtime.py                    # 榛樿 all锛欰lpine + QEMU
python3 scripts/fetch-linux-runtime.py --components alpine # 鍙洿鏂?Alpine锛坘ernel+rootfs+iOS rootfs锛?
python3 scripts/fetch-linux-runtime.py --components qemu   # 鍙洿鏂?Android QEMU锛堜笉纰?Alpine锛?
```

- 绗竴娆＄敓鎴愬繀椤昏窇 `all`锛涗箣鍚庡彧鏇存柊鏌愪釜缁勪欢鏃讹紝鏈€変腑鐨勪骇鐗╋紙assets / jniLibs / manifest 娈碉級
  鍘熸牱淇濈暀锛?
- `--components alpine` 浼氶噸鏂扮敓鎴?`rootfs.cpio`/`rootfs.tar`銆佹洿鏂?iOS `Resources/rootfs.tar`銆?
  鏇存柊 manifest 鐨?Alpine/kernel/rootfs 娈碉紱涓嶄細鍔?`jniLibs/`锛?
- `--components qemu` 鍙噸鍐?`jniLibs/` 鍜?manifest 鐨?`qemu` 娈碉紱涓嶄細涓嬭浇 Alpine 浜х墿銆?

姝ラ锛?

1. 鎵撳紑 `runtime.lock.json`锛屾洿鏂帮細
   - `alpine.version` / `alpine.releaseBase`锛堜緥濡?`v3.24` 鈫?`v3.25`锛夛紱
   - `alpine.kernel.package/version/url/bytes/sha256/image/release`锛?
   - `alpine.artifacts.minirootfs.path/bytes/sha256`锛?
   - `alpine.persist.packages` 閲?e2fsprogs 鍙婂叾渚濊禆鐨勭増鏈?sha锛堝彧鏈?Android disk 妯″紡鐢紱
     浠撳簱鍒嗘敮鐢辫剼鏈粠 `releaseBase` 鎺ㄥ锛?*涓嶈**鍦ㄨ剼鏈噷鍐欐鍒嗘敮锛夛紱
   - `alpine.modules` 鐨勬潯鐩槸鐩稿 `lib/modules/<release>/` 鐨勮矾寰勶紱鍙鏂板唴鏍哥殑妯″潡甯冨眬涓嶅彉灏?
     涓嶇敤鏀癸紝鍙樹簡瑕佸悓姝ワ紙鑴氭湰浼氶€愪釜鏍￠獙锛岀己涓€涓洿鎺ュけ璐ワ級銆?
2. 涓嬭浇鏂板寘骞剁畻 sha256锛堢増鏈粠 APKINDEX/鐩綍椤靛彇锛夛細
   ```bash
   curl -fLO https://dl-cdn.alpinelinux.org/alpine/v3.25/main/aarch64/linux-virt-<ver>.apk
   shasum -a 256 linux-virt-<ver>.apk
   ```
3. 閲嶆柊鐢熸垚杩愯鏃讹細
   ```bash
   python3 scripts/fetch-linux-runtime.py --components alpine
   ```
   鑴氭湰浼氭牎楠?kernel/modules 鏉ヨ嚜鍚屼竴涓寘锛涗笉涓€鑷存椂瀹㈡埛鏈轰細琛ㄧ幇涓衡€滄病缃戝崱 / `/mnt/host` 绌衡€濓紝
   鎵€浠ヤ笉瑕佸彧鏇挎崲 kernel 涓嶆崲 modules銆?
4. iOS 鐨?rootfs **鐢辫剼鏈敓鎴愬苟鑷姩鎷疯礉**锛屼笉鏄崟鐙笅杞?raw minirootfs锛?
   - `fetch-linux-runtime.py --components alpine` 浼氭妸鍚屼竴浠界敓鎴愮殑
     `runtime/android/assets/linux/rootfs.tar` 鎷峰埌
     `ios/Sources/LinuxPlugin/Resources/rootfs.tar`锛涜繖浠?tar 閲屽寘鍚?`/init`銆乣/etc/capinux/*`銆?
     e2fsprogs 绛夛紝**涓嶈鐢?raw `alpine-minirootfs-*.tar.gz` 瑕嗙洊**锛堜細涓㈣繖浜涙枃浠讹級锛?
   - 璇ユ枃浠惰鎻愪氦锛汣I 鍙牎楠屼粨搴撻噷鐨勮繖浠斤紙瑙?`.github/workflows/ios.yml`锛夛紝涓嶅啀鎸夊浐瀹氱増鏈笅杞斤紱
   - 鍙洿鏂?iOS rootfs锛氳窇 `--components alpine` 鍗冲彲锛沗npx cap sync ios` 鍙湪
     Package.swift/鎻掍欢鎺ョ嚎鍙樺寲鏃舵墠闇€瑕侊紝鍗曠函鎹?rootfs 鏂囦欢涓嶉渶瑕侊紱
   - iOS 涓嶉渶瑕?Alpine 鍐呮牳/妯″潡锛坕SH 鑷繁妯℃嫙鍐呮牳锛夛紝浣?minirootfs 鐨?musl/ABI 瑕佽兘璺戝湪 iSH 鐨?
     arm64 涓婏紱鍏堝皬鐗堟湰鍗囩骇锛屽埆璺ㄥお澶氥€?

   > **rootfs 鍙樹簡鎬庝箞璁╄€佺敤鎴蜂篃鐢熸晥锛?*
   > 鏋勫缓鑴氭湰浼氭妸 `scripts/vm/*` 鐨勫唴瀹瑰搱甯屽啓鎴愬鎴锋満閲岀殑 `/etc/capinux/rootfs-version`銆?
   > 纾佺洏妯″紡鍚姩鏃?`init-bootstrap.sh` 浼氭嬁瀹冨拰纾佺洏涓婄殑姣斿锛氫笉涓€鑷村氨**鍙鐩?*
   > `/init` 鍜?`/etc/capinux/*`锛堢敤鎴?`apk add` 鐨勫寘鍜屾暟鎹笉鍔級锛岀劧鍚?`switch_root`銆?
   > 鎵€浠ュ崌绾ф彃浠?*涓嶉渶瑕?*璁╃敤鎴烽噸瑁呮垨 `reset()`锛況am 妯″紡鏈潵灏辨瘡娆″叏鏂般€?

   > **disk 妯″紡娉ㄦ剰锛?026-12 鏇存柊锛?*锛?
   > - 棣栨鍚姩/淇鏃讹紝rootfs 鐨?tar锛?.5MB gz / 12.8MB 瑙ｅ帇锛夊厛瑙ｅ埌 initramfs 鐨?RAM
   >   鏆傚瓨锛屾牎楠?`/usr/lib/libapk.so.3.0.0` 瀹屾暣鍚庡啀鎷峰埌 ext4锛屾渶鍚?`rm -rf`锛涘嘲鍊肩害
   >   **13MB**锛屼笉鏄妸 1鈥?GB 鐨勭鐩橀暅鍍忚杩涘唴瀛樸€傝繖鏍峰仛鏄洜涓?QEMU 11.1.4 + TCG 涓?
   >   鐩存帴 `gzip | tar` 鍒?ext4 瀹炴祴浼氬伓鍙戝彧瑙ｄ竴鍗婏紙apk 鐨?libapk 鍙?0 瀛楄妭锛夈€?
   > - 鏃х増鐣欎笅鐨勫崐鎴愬搧鐩橈紙`/init` 瀛樺湪浣?libapk 0 瀛楄妭锛夊惎鍔ㄦ椂浼氳妫€娴嬪埌骞惰嚜鍔ㄤ慨澶嶏細
   >   涓?mkfs銆佷繚鐣欑敤鎴锋暟鎹紝鐢?RAM 鏆傚瓨瀹屾暣瑕嗙洊涓€閬嶃€?
   > - 鍐呮牳妯″潡鐢?`init-bootstrap.sh` 鍦?`switch_root` 鍓嶄粠 **initramfs** 鍚屾鍒扮鐩樼殑
   >   `opt/capinux/modules`锛屼笉鍐嶄緷璧?`rootfs.tar` 瑙ｅ寘锛堟煇浜?BusyBox tar 浼氭妸妯″潡瑙ｆ垚
   >   0 瀛楄妭锛屼笖浼氳繛甯﹀悗闈㈢殑 `/sbin`銆乣/usr` 缂哄け锛涘疄娴?Alpine 3.25锛夈€傛墍浠?
   >   `rootfs.tar` 閲?*涓嶅啀甯?* `.ko`锛屾ā鍧楀彧鏈?initramfs 杩欎竴浠姐€?
   > - `stop()` 鏄紭闆呭仠鏈猴紝浼?flush锛沗stop({force:true})` 鏄‖鏉€锛屽彲鑳戒涪鏈?flush 鐨勫啓鍏ャ€?
   >   鎸佷箙鍖栭獙璇?鐢熶骇璇风敤 `stop()`锛屾垨鍏?`exec('sync')` 鍐?force銆?
   > - 璺?*澶х増鏈?*锛堝 3.23 鈫?3.25锛夌殑鏃?`disk.img` 鐨?**userland 涓嶄細鑷姩鍗囩骇**锛?
   >   鐑慨鍙鐩?`/init`銆乣/etc/capinux` 鍜屽唴鏍告ā鍧椼€傝鏂?userland 璇?
   >   `reset({deleteDisk:true})`锛堜細娓呮暟鎹級鎴栧厛鍦ㄥ鏈洪噷 `apk upgrade`銆?
5. 鏋勫缓 + 鍥炲綊锛?
   - Android锛歚apk` 鍙敤銆乣uname -r` 涓?`manifest.kernelRelease` 涓€鑷淬€?p `/mnt/host`銆?
     `rootfsMode:'disk'` 棣栨 mkfs 鎴愬姛锛?
   - iOS锛歚start()`銆乣exec('uname -a')`銆乣apk --version`銆乣/mnt/host`銆乤utotest銆?

### 11.3 鍗囩骇 Android QEMU

QEMU 鏉ヨ嚜 Termux 鐨?bionic 鏋勫缓锛堜笉鏄畼鏂?QEMU Android 鍖咃級锛岀増鏈彿甯?epoch锛坄1:`锛夈€?

1. 鐪?Termux 褰撳墠鐗堟湰锛?
   ```bash
   curl -fsSL https://packages.termux.dev/apt/termux-main/dists/stable/main/binary-aarch64/Packages.gz \
     | gzip -dc | awk '/^Package: qemu-system-aarch64-headless$/{f=1} f&&/^Version:/{print;exit}'
   ```
2. 鏇存柊 `runtime.lock.json 鈫?qemu.version`锛堝寘鍚?`1:` 鍓嶇紑锛夛紱
3. 鍙噸鏂扮敓鎴?QEMU 缁勪欢锛堜笉浼氫笅杞?閲嶅缓 Alpine锛夛細
   ```bash
   python3 scripts/fetch-linux-runtime.py --components qemu
   ```
   鑴氭湰浼氶噸鏂拌В鏋?Termux index銆佽В鍖?binary + `usr/lib/*.so*` 闂寘锛岄噸鍐?`jniLibs/` 骞跺彧鏇存柊
   `manifest.json` 鐨?`qemu` 娈点€傚鏋?Termux 鐨勭増鏈拰 lock 涓嶄竴鑷达紝鑴氭湰浼氳鍛婏紝
   鎸夋彁绀烘洿鏂?lock 鍚庡啀璺戯紝閬垮厤 manifest 閲岀殑鐗堟湰鍜屽疄闄呬骇鐗╀笉涓€鑷淬€?
4. 鍥炲綊锛?
   - APK 鐨?`lib/arm64-v8a/` 閲屾湁 QEMU 鍜屾墍鏈変緷璧栧簱锛?
   - `start()` 鑳?boot锛圦EMU 鐗堟湰鍙樺寲鍙兘褰卞搷 chardev/9p 鍙傛暟锛夛紱
   - `exec`銆乣write`銆乣sendKey`銆佸叡浜洰褰曘€乨isk 妯″紡锛?
   - 濡傛灉 QEMU 鏂扮増闇€瑕佹柊鐨?`.so`锛宍DT_NEEDED` 闂寘浼氳嚜鍔ㄥ甫涓婏紱缂哄簱浼氬湪 logcat 閲?
     `CANNOT LINK EXECUTABLE`銆?

### 11.4 鍗囩骇 iOS iSH 寮曟搸锛堢淮鎶ょ敤锛涙棩甯镐笉闇€瑕侊級

> **浠撳簱宸插甫棰勭紪璇戝紩鎿?*锛歚ios/CapISH.xcframework` + `ios/ish-headers`锛坕SH `c5c264d`锛?
> 2026-12-12锛孹code 16.4锛夊凡缁忓叆搴擄紱clone 鍚?`npx cap sync ios` + Xcode 鐩存帴鏋勫缓锛?
> **涓嶉渶瑕佺紪璇?iSH**銆備笅闈㈠彧鍦ㄥ崌绾?iSH/鏀?C 浠ｇ爜鏃舵墽琛岋紱**鍏堝浠芥棫寮曟搸锛屼笉瑕佺洿鎺ュ垹**銆?

瀹屾暣姝ラ銆佸師鐞嗐€佽ˉ涓佸拰瑁佸壀瑙?**[ISH-IOS.md](ISH-IOS.md)**銆傛渶鐭祦绋嬶細

```bash
cd plugins/capacitor-linux
# 鍏堝浠斤紙涓嶈鍒犳帀鍙敤鐨勬棫寮曟搸锛涜剼鏈細瑕嗙洊锛?
cp -a ios/CapISH.xcframework ios/CapISH.xcframework.bak-$(date +%Y%m%d)
rm -rf ios/ish-vendor ios/ish-build
ISH_COMMIT=<new-sha> bash scripts/fetch-ish-ios-runtime.sh
npx cap sync ios
# xcodebuild + 妯℃嫙鍣?autotest
```

娉ㄦ剰锛?

- **鎸囧畾浜嗘柊 commit 鏃惰剼鏈細鏍￠獙 vendor**锛氬鏋?`ios/ish-vendor` 鍋滃湪鍒殑 commit锛岃剼鏈洿鎺ユ姤閿?
  骞舵彁绀?`rm -rf ios/ish-vendor`锛堜互鍓嶅彧"澶嶇敤"涓嶆牎楠岋紝`ISH_COMMIT=<new>` 浼氶潤榛樻瀯寤烘棫寮曟搸锛夛紱
- 鍏堢湅 `scripts/patches/*.patch` 鏄惁杩樿兘 apply锛涗笉鑳?apply 灏辫鎸夋柊婧愮爜閲嶅仛琛ヤ竵锛?
- iSH 鏄?**GPLv3**锛屽崌绾?鍒嗗彂鍓嶇‘璁よ鍙瘉涔夊姟锛?
- 鍗囩骇鍚庡鏋?`ISHShellExecutor.h` 鐨勬帴鍙ｅ彉浜嗭紝`CapISHBridge` 鍙兘瑕佽窡鐫€鏀癸紱
- 鍥炲綊锛歚getCapabilities()`銆乣start()`銆乣exec`銆乣write/sendKey`銆乣/mnt/host`銆乤utotest銆?

### 11.5 鍗囩骇鍚庣殑缁熶竴楠屾敹

```bash
npm run build:plugins
npx cap sync            # 娉ㄦ剰涓嶆槸 copy
# Android
cd android && ./gradlew assembleDebug
# iOS
xcodebuild ... ARCHS=arm64 EXCLUDED_ARCHS=x86_64 build
```

- `npm run verify:ios` / `npm run audit:plugins` 閫氳繃锛沗npx tsc --noEmit`锛堟彃浠剁洰褰曪級閫氳繃锛?
- **iOS**锛歱ush 瑙﹀彂 CI锛宍.github/workflows/ios.yml` 閲?`PLUGIN_CHECKS` 蹇呴』鍏?`true`
  锛坄exec/bulkWrite/vmState/interrupt/mirror/persistence/modes/network/share/writeWritten/nativeBridge`锛夛紝
  绔彛杞彂杩樿杩?瀹夸富渚?curl"閭ｄ竴姝ワ紱`LN_DEMO_RESULT`/`PLUGIN_LN` 鏍￠獙鍘熺敓鈫斿鏈哄弻鍚戠ず渚嬶紱
- **Android 鐪熸満**锛堢害 5 鍒嗛挓锛夛細
  ```bash
  VITE_AUTOTEST=1 VITE_AUTOTEST_ONLY=final npm run build
  npx cap sync android
  (cd android && ./gradlew assembleDebug)
  adb -s <serial> install -r android/app/build/outputs/apk/debug/app-debug.apk
  adb -s <serial> shell am start -n com.myapp.testionic/.MainActivity
  adb -s <serial> logcat -d -s Capacitor/Console:* | grep PLUGIN_FINAL
  ```
  鏈熸湜锛歚2.start` running銆乣3.utf8_exec` 鏃?`锟絗銆乣4.ansi_*` 鏃?ESC銆乣5.keys` 鍏ㄥ銆?
  `6.apk_add` code 0銆乣7.port_forward` active銆乣8.after_interrupt` code 0銆?
  `10.stop_during_exec` aborted銆乣11.big_output` truncated锛?
- **鎸佷箙鐩?*锛歚VITE_AUTOTEST_ONLY=disk`锛堜細椤哄甫楠岃瘉"鑰佺鐩樿剼鏈儹淇?锛夛紱
- **鍘嬪姏**锛歚VITE_AUTOTEST_ONLY=stress`锛?
- 璁板綍鏂扮増鏈埌 README 鐨勩€屽綋鍓嶉攣瀹氱増鏈€嶅拰 `runtime.lock.json` 鐨勬敞閲娿€?

### 11.6 鍥炴粴


- Android锛歚git checkout -- runtime.lock.json`锛岄噸鏂拌窇 `fetch-linux-runtime.py`锛岄噸瑁?APK锛?
- iOS锛歚git checkout -- runtime.lock.json` 涓嶆仮澶嶅紩鎿庯紱閲嶆柊鐢ㄦ棫 `ISH_COMMIT` 鏋勫缓
  锛堝垹 vendor/build/xcframework锛夛紝rootfs 涔熻鍥炲埌瀵瑰簲 Alpine 鐗堟湰锛?
- 淇濈暀涓婁竴鐗?APK/IPA 鎴栨ā鎷熷櫒 App 瀹瑰櫒锛岄伩鍏嶅崌绾уけ璐ュ悗鏃犳硶瀵圭収銆?

### 11.7 鍗囩骇鍚庨渶瑕侀噸鏂扮敓鎴?/ 鎻愪氦鐨勪骇鐗?

| 浜х墿 | 璋佺敓鎴?| 瑕佷笉瑕佸叆搴?|
|---|---|---|
| `runtime/android/assets/linux/{kernel,rootfs.cpio,rootfs.tar,manifest.json}` | `fetch-linux-runtime.py` | 鉂?涓嶅叆搴擄紙clean clone 閲嶆柊鐢熸垚锛?|
| `runtime/android/jniLibs/arm64-v8a/*.so`锛圦EMU + 闂寘锛?| 鍚屼笂 | 鉂?涓嶅叆搴?|
| `ios/Sources/LinuxPlugin/Resources/rootfs.tar` | 鍚屼笂锛堣剼鏈細鍚屾鎷蜂竴浠斤級 | 鉁?**瑕佹彁浜?*锛坕OS 浠?SPM 璧勬簮璇伙級 |
| `ios/CapISH.xcframework` | `fetch-ish-ios-runtime.sh` | 鉁?**瑕佹彁浜?*锛堥缂栬瘧寮曟搸锛孏PLv3锛?|
| `runtime.lock.json` | 鎵嬪伐缁存姢 | 鉁?瑕佹彁浜わ紙鐗堟湰 + sha256 鐨勫敮涓€鏉ユ簮锛?|

> 鍙敼 `scripts/vm/*`锛堝鎴锋満鑴氭湰锛夋椂锛氶噸璺?`fetch-linux-runtime.py` 鍗冲彲锛宍runtime.lock.json`
> 涓嶇敤鍔紱鐗堟湰鎴充細鑷姩鍙橈紝鑰佺鐩樼敤鎴蜂笅娆″惎鍔ㄦ椂琚儹淇€?
>
> **缁勪欢鍖栦骇鐗?*锛歚--components alpine` 璐熻矗 kernel / rootfs / iOS rootfs锛?
> `--components qemu` 璐熻矗 `jniLibs/`銆俰OS rootfs 鏄剼鏈敓鎴愮殑 tar锛堝惈 `/init`銆乣/etc/capinux`銆?
> e2fsprogs锛夛紝**涓嶈鐢?raw minirootfs 瑕嗙洊**锛汣I 鍙牎楠屾彁浜ょ殑杩欎唤锛堜笉鍐嶆寜鍥哄畾鐗堟湰涓嬭浇锛夈€?

### 11.8 鏈鍗囩骇瀹炴祴锛?026-12-12锛?

浠?**3.23.8 / 6.18.65 / QEMU 1:11.1.3** 鍗囧埌 **3.25.0 / 7.3.8 / QEMU 1:11.1.4**锛屾寜鏈枃鏂规硶瀹屾暣璧拌繃涓€閬嶏細

| 椤?| 缁撴灉 |
|---|---|
| 鐗堟湰鍙戠幇 | `latest-stable` = 3.25.0锛沗linux-virt` = 7.3.8-r0锛坮elease 7.3.8-0-virt锛夛紱minirootfs 3.25.0锛汿ermux QEMU 1:11.1.4 |
| `--components qemu` | 鉁?鍙噸鍐?`jniLibs/` + manifest 鐨?qemu 娈碉紱kernel/rootfs/iOS rootfs 瀛楄妭涓嶅彉 |
| `--components alpine` | 鉁?鍙噸寤?kernel/rootfs/iOS rootfs锛沯niLibs/QEMU 瀛楄妭涓嶅彉 |
| `--components all`锛堥粯璁わ級 | 鉁?鍏ㄩ噺閲嶆柊鐢熸垚锛況untime 91.8 MB |
| Android 鐪熸満 ram | 鉁?`getInfo` = 3.25.0 / 7.3.8-0-virt / 1:11.1.4锛涘惎鍔?15.3s锛沗apk-tools 3.0.11`銆丏NS銆乣/mnt/host` 姝ｅ父 |
| Android 鐪熸満 disk锛堟柊鐩橈級 | 鉁?棣栨 mkfs + RAM 鏆傚瓨 + 鎷风洏 52.5s锛沗/dev/vda` 973.4M/16.4M used锛沞th0 10.0.2.15锛?p锛沞xec-agent锛沗apk add`/`httpd` 姝ｅ父 |
| disk 鏃у崐鎴愬搧鐩樹慨澶?| 鉁?56.4s锛涙娴嬪埌 libapk 0 瀛楄妭鍚庤嚜鍔?RAM 鏆傚瓨瑕嗙洊锛沗apk`/`httpd` 鎭㈠锛涚敤鎴锋暟鎹繚鐣?|
| disk 鐑慨锛堟敼 stamp 閲嶅惎锛?| 鉁?30鈥?5s锛涙ā鍧?缃戠粶/9p 姝ｅ父 |
| disk 鎸佷箙鍖?| 鉁?浼橀泤 `stop()` + `sync` 鍚庢枃浠朵繚鐣欙紱`force:true` 纭潃鍙兘涓㈡湭 flush 鍐欙紙瑙?11.2 娉ㄦ剰锛?|
| `VITE_AUTOTEST_ONLY=final`锛堢湡鏈猴級 | 鉁?17 鏉″叏杩囷紱start/UTF-8/ANSI/keys/apk add/port forward/ctrl-c/big output(8MiB 鎴柇)/stop during exec |
| `VITE_AUTOTEST_ONLY=stress`锛堢湡鏈猴級 | 鉁?A鈥揌 鍏ㄨ繃锛?0 娆?exec銆乪xit 0/1/42銆乻tdout/stderr 鍒嗙銆?08KB/20001 琛屻€?/5 涓柇銆佸苟鍙戙€乼imeout 鍚庢仮澶?|
| `VITE_AUTOTEST_ONLY=disk`锛堢湡鏈猴級 | 鉁?鍏ㄨ繃锛涘惈 `httpd=/usr/sbin/httpd`銆乣wget=PORT_FWD_OK`銆乵irror set/reset銆侀噸鍚悗 stamp/鐘舵€?|
| `VITE_AUTOTEST_ONLY=linux`锛堢湡鏈猴級 | 鉁?`PLUGIN_CHECKS` 12 椤瑰叏 true锛沗PLUGIN_AUTOTEST_RESULT.ok:true`锛沶ativeBridge銆丆I 杞彂 28090 瀹夸富 curl `PORT_FWD_OK` |
| x86_64 妯℃嫙鍣?| 鉁?`supported:false`锛坮easons: 鏃?arm64-v8a锛夛紱`start/restart` 鈫?`UNSUPPORTED_DEVICE`锛沗exec/write/sendKey` 鈫?`VM_NOT_RUNNING`锛涚鍙ｈ浆鍙戝彲寤轰絾 `active:false` |
| iOS CI | 鉁?run `48981985241` 鍏ㄧ豢锛沗PLUGIN_CHECKS` 12 椤瑰叏 true锛坄exec/bulkWrite/vmState/interrupt/mirror/persistence/modes/network/share/writeWritten/xterm/nativeBridge`锛夛紱浣跨敤鎻愪氦鐨勭敓鎴?rootfs |

**杩欐鏇存柊鏂规硶鏈韩鍙戠幇骞朵慨澶嶇殑闂**锛?

1. `fetch-linux-runtime.py` 閲?persist 鍖呯殑浠撳簱鍒嗘敮鍐欐 `v3.23`锛屽彧鏀?lock 浼?404 鈫?鏀逛负浠?
   `releaseBase` 鎺ㄥ锛?
2. `rootfs.tar` 閲岀殑鍐呮牳妯″潡鍦?Alpine 3.25 鐨?BusyBox tar 涓嬭瑙ｆ垚 0 瀛楄妭锛屼笖浼氳繛甯﹀悗闈㈢殑
   `/sbin`銆乣/usr` 缂哄け 鈫?纾佺洏 tar 涓嶅啀甯︽ā鍧楋紝`init-bootstrap.sh` 浠?initramfs 鍚屾
   锛堝崟涓€鏁版嵁婧愶級锛?
3. QEMU 11.1.4 + TCG 涓嬫妸 tar 鐩存帴瑙ｅ埌 ext4 浼氬伓鍙戝彧瑙ｄ竴鍗婏紙libapk 0 瀛楄妭锛夆啋 鍏堣В鍒?RAM
   鏆傚瓨銆佹牎楠屽摠鍏点€佸啀鎷风洏锛涘凡鍧忕洏鑷姩淇锛?1.2 娉ㄦ剰锛夛紱
4. iOS CI 鍐欐涓嬭浇 3.23.8 鐨?raw minirootfs 瑕嗙洊鎻愪氦鐨?rootfs 鈫?鏀逛负鏍￠獙鎻愪氦鐨勭敓鎴?rootfs锛?
5. README 鍘熸楠よ浜烘墜鍔?`curl` raw minirootfs 鍒?iOS 鈫?宸叉敼涓衡€滆剼鏈嚜鍔ㄧ敓鎴?鎷疯礉锛?
   涓嶈鐢?raw 瑕嗙洊鈥濓紱
6. 缁勪欢鍖栵細`--components alpine|qemu|all`锛屾湭閫変腑鐨勪骇鐗╁師鏍蜂繚鐣欙紱绗竴娆″繀椤?all锛?
7. Linux 鎺㈤拡鍦?Android 涓婄殑 3 涓亣澶辫触锛坮am 鎸佷箙鍖栥€丆trl-C 鍦?256KB 鍐欎箣鍚庛€乤pk 90s
   瓒呮椂锛夆啋 鎺㈤拡鏀逛负 Android 鎸佷箙鍖栧厛鍒?disk銆丆trl-C/mirror 鏀惧埌 bulk 涔嬪墠銆乤pk 瓒呮椂
   240s锛沬OS CI 鍚屾瑕嗙洊銆?

## 12. 涓庡師鐢熶唬鐮佷簰鐩搁€氫俊

> 鐩爣锛欰pp 鍘熺敓灞傦紙Android Java/Kotlin銆乮OS Swift/ObjC锛夊拰 Linux 瀹㈡満**鍙屽悜**鏀跺彂鏁版嵁锛?
> 涓よ竟閮借兘鎷垮埌瀵规柟鐨勫洖澶嶃€?*涓嶉渶瑕佺粰鎻掍欢鏂板浠讳綍 API**锛氭彃浠跺彧璐熻矗鍚姩瀹㈡満銆?
> 绔彛杞彂銆乣exec`锛涙暟鎹潰灏辨槸鏅€?TCP銆?
>
> 鏈粨搴撻噷鏈変竴涓?*鍙繍琛?*鐨勫畬鏁寸ず渚嬶細
> JS 瑁呴厤 [`src/lib/linux-native-demo.js`](../../src/lib/linux-native-demo.js)銆?
> Android [`LinuxNativeBridgeDemo.java`](../../android/app/src/main/java/com/myapp/testionic/LinuxNativeBridgeDemo.java)銆?
> iOS [`AppDelegate.swift`](../../ios/App/App/AppDelegate.swift)锛坄LinuxNativeBridgeDemo`锛夈€?
> iOS CI 鐢?`--ln-demo` 鍚姩瀹冨苟鏂█涓や釜鏂瑰悜閮芥垚鍔熴€?

### 12.1 鍘熺悊

```
        App 杩涚▼锛圵ebView + 鍘熺敓浠ｇ爜锛?
        鈹屸攢鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹?
        鈹?鍘熺敓鐩戝惉 127.0.0.1:29999      (瀹㈡満 鈫?鍘熺敓)    鈹?
        鈹?鍘熺敓杩?  127.0.0.1:28999      (鍘熺敓 鈫?瀹㈡満)    鈹?
        鈹斺攢鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈻测攢鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹攢鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹?
                 鈹?瀹㈡満杩?10.0.2.2 / 127.0.0.1 鈹?setPortForward(28999 鈫?19999)
                 鈹?                            鈻?
        鈹屸攢鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹粹攢鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹?
        鈹?Linux 瀹㈡満锛圦EMU / iSH锛?                      鈹?
        鈹?灏忔湇鍔★細鐩戝惉 19999锛涗富鍔ㄨ繛瀹夸富 29999            鈹?
        鈹斺攢鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹?
```

- 瀹㈡満鏄?*鐙珛鐨勪竴鍙?Linux**锛屾湁鑷繁鐨?`127.0.0.1` 鍜?eth0 `10.0.2.15`锛?
- **鍘熺敓 鈫?瀹㈡満**锛氬鏈洪噷璧?TCP 鏈嶅姟锛沗setPortForward({ hostPort, guestPort })` 鎶婂涓?
  `127.0.0.1:hostPort` 鏄犲皠鍒板鏈猴紱鍘熺敓鐢ㄦ櫘閫?`Socket` 杩炪€?
- **瀹㈡満 鈫?鍘熺敓**锛氬師鐢熷湪 `127.0.0.1:port` 鐩戝惉锛涘鏈鸿繛 `10.0.2.2:port`
  锛圓ndroid锛歈EMU/SLIRP 浼氭妸瀹冪炕璇戞垚瀹夸富 `127.0.0.1`锛夋垨 `127.0.0.1:port`
  锛坕OS锛氬鏈?socket 灏辨槸瀹夸富 socket锛夈€?
- **涓€鏉?TCP 杩炴帴澶╃劧鍏ㄥ弻宸?*锛氬彧瑕佸涓诲厛鍙戣捣锛堢粡绔彛杞彂锛夛紝瀹㈡満鍙互闅忔椂鍦ㄥ悓涓€鏉¤繛鎺ヤ笂鍥炲啓锛?
  涓嶉渶瑕佷緷璧栤€滃鏈轰富鍔ㄨ繛瀹夸富鈥濋偅鏉¤矾寰勩€?

鍦板潃閫熸煡锛?

| 鍦板潃 | 鏄皝 | 璋佸彲浠ヨ繛 |
|---|---|---|
| 瀹㈡満 `127.0.0.1` | 瀹㈡満鑷繁鐨?loopback | 鍙湁瀹㈡満鍐呴儴锛?*Android 绔彛杞彂杩炰笉鍒?*锛坔ostfwd 杩炵殑鏄?`10.0.2.15`锛夛紱iOS 鍙互锛堝鏈?socket 灏辨槸瀹夸富 socket锛?|
| 瀹㈡満 `10.0.2.15` | 瀹㈡満 eth0锛圦EMU 闈欐€佸垎閰嶏級 | 瀹㈡満鍐呴儴锛汚ndroid `hostfwd` 瀹為檯杩炵殑灏辨槸瀹?|
| 瀹㈡満 `10.0.2.2` | SLIRP 缃戝叧 = 瀹夸富 | 瀹㈡満锛圓ndroid锛夆啋 瀹夸富 `127.0.0.1` |
| 瀹夸富 `127.0.0.1` | 鎵嬫満 / 妯℃嫙鍣?loopback | App 鍘熺敓浠ｇ爜銆乄ebView銆佸悓涓€鍙拌澶囩殑鍏跺畠 App |

### 12.2 瀹㈡満閲岀殑銆屽皬鏈嶅姟銆嶏紙agent锛?

> 杩欓噷鐨?**agent 鏄€滃父椹诲皬鍔╂墜绋嬪簭鈥?*锛屼笉鏄?AI/LLM锛氬畠鍙槸鏀朵竴琛岃姹傘€佸仛涓€浠朵簨銆佸洖涓€琛屻€?
> 鎻掍欢鍐呴儴鐨?`/run/exec-agent.sh` 灏辨槸鍚岀被涓滆タ锛堟枃浠剁増锛夛紱杩欓噷鏄?TCP 鐗堛€?

```sh
#!/bin/sh
# ln-agent.sh <host> <native-port> <guest-port>
# Android: host=10.0.2.2   iOS: host=127.0.0.1
HOST=${1:-10.0.2.2}
NATIVE_PORT=${2:-29999}
GUEST_PORT=${3:-19999}
ACK_FILE=/tmp/ln-guest-ack.txt

cat > /tmp/ln-handler.sh <<'H'
#!/bin/sh
read -r line
case "$line" in
  NATIVE_TO_GUEST*) echo "GUEST_ACK ${line#NATIVE_TO_GUEST }" ;;
  *) echo "GUEST_UNKNOWN $line" ;;
esac
H
chmod +x /tmp/ln-handler.sh

# 1) 鍘熺敓 -> 瀹㈡満锛氱洃鍚墍鏈夊湴鍧€锛圓lpine 鐨?busybox nc 榛樿 :: 鍙屾爤锛?
nc -lk -p "$GUEST_PORT" -e /tmp/ln-handler.sh &

# 2) 瀹㈡満 -> 鍘熺敓锛氫富鍔ㄨ繛瀹夸富锛屾妸鍘熺敓 ACK 璁板埌鏂囦欢閲岋紝渚涙祴璇?璋冪敤鏂硅鍙?
i=0
while [ $i -lt 240 ]; do
  ack=$(printf 'GUEST_TO_NATIVE hello-from-guest\n' | nc -w 2 "$HOST" "$NATIVE_PORT")
  if [ -n "$ack" ]; then
    printf '%s\n' "$ack" > "$ACK_FILE"
    echo "GUEST_GOT [$ack]"
    break
  fi
  i=$((i+1))
  sleep 0.5
done
wait
```

璇存槑锛?

- `nc -lk` 鏄?BusyBox 1.37 鐨勨€滄寔缁洃鍚?+ 姣忎釜杩炴帴璺?`-e` 绋嬪簭鈥濓紱
- 瀹㈡満鏈嶅姟蹇呴』鐩戝惉 `10.0.2.15` 鎴栨墍鏈夊湴鍧€锛坄0.0.0.0` / `::`锛夛紝**涓嶈兘鍙洃鍚?`127.0.0.1`**锛圓ndroid锛夛紱
- iOS 涓?`HOST` 鐢?`127.0.0.1`锛汚ndroid 鐢?`10.0.2.2`銆?

### 12.3 JS 渚ц閰嶏紙鐜版湁鎻掍欢 API锛?

```js
import { Linux } from 'capacitor-linux';
import { Capacitor } from '@capacitor/core';

const host = Capacitor.getPlatform() === 'ios' ? '127.0.0.1' : '10.0.2.2';

await Linux.start();

// 鎶?12.2 鐨勮剼鏈啓杩涘鏈哄苟鍚姩锛堝疄闄呴」鐩噷鍙互鐩存帴鏀?rootfs锛屾垨鐢卞師鐢熷啓 /mnt/host锛?
const script = `
cat > /tmp/ln-handler.sh <<'H'
#!/bin/sh
read -r line
case "$line" in
  NATIVE_TO_GUEST*) echo "GUEST_ACK \${line#NATIVE_TO_GUEST }" ;;
  *) echo "GUEST_UNKNOWN $line" ;;
esac
H
cat > /tmp/ln-agent.sh <<'A'
#!/bin/sh
nc -lk -p 19999 -e /tmp/ln-handler.sh &
i=0
while [ $i -lt 240 ]; do
  ack=$(printf 'GUEST_TO_NATIVE hello-from-guest\\n' | nc -w 2 ${host} 29999)
  if [ -n "$ack" ]; then
    printf '%s\\n' "$ack" > /tmp/ln-guest-ack.txt
    break
  fi
  i=$((i+1))
  sleep 0.5
done
wait
A
chmod +x /tmp/ln-handler.sh /tmp/ln-agent.sh
sh /tmp/ln-agent.sh >/tmp/ln-agent.log 2>&1 &
echo AGENT_STARTED
`;
await Linux.exec({ command: script, timeoutMs: 30000 });

// 鍘熺敓 -> 瀹㈡満锛氬涓?127.0.0.1:28999 杞彂鍒板鏈?19999
await Linux.setPortForward({ hostPort: 28999, guestPort: 19999 });
```

> 瀹屾暣鍙繍琛岀増灏辨槸 [`src/lib/linux-native-demo.js`](../../src/lib/linux-native-demo.js)
> 锛坄setupLinuxNativeDemo()` / `readLinuxNativeGuestAck()`锛夛紝涓婇潰鐨勮剼鏈笌瀹冧竴鑷淬€?

### 12.4 Android 鍘熺敓渚?

```java
// 1) 瀹㈡満 -> 鍘熺敓锛氱洃鍚?loopback锛堝鏈鸿繛 10.0.2.2:29999 浼氬埌杩欓噷锛?
try (ServerSocket server = new ServerSocket(29999, 8, InetAddress.getByName("127.0.0.1"))) {
    try (Socket inbound = server.accept()) {
        BufferedReader r = new BufferedReader(
                new InputStreamReader(inbound.getInputStream(), StandardCharsets.UTF_8));
        String guestMsg = r.readLine();                  // GUEST_TO_NATIVE hello-from-guest
        BufferedWriter w = new BufferedWriter(
                new OutputStreamWriter(inbound.getOutputStream(), StandardCharsets.UTF_8));
        w.write("NATIVE_ACK " + guestMsg.replaceFirst("^GUEST_TO_NATIVE\\s*", "") + "\n");
        w.flush();
    }
}

// 2) 鍘熺敓 -> 瀹㈡満锛氳繛绔彛杞彂鐨勫涓荤鍙ｏ紙28999 -> 瀹㈡満 19999锛?
try (Socket outbound = new Socket("127.0.0.1", 28999)) {
    BufferedWriter w = new BufferedWriter(
            new OutputStreamWriter(outbound.getOutputStream(), StandardCharsets.UTF_8));
    BufferedReader r = new BufferedReader(
            new InputStreamReader(outbound.getInputStream(), StandardCharsets.UTF_8));
    w.write("NATIVE_TO_GUEST hello-from-native\n");
    w.flush();
    String reply = r.readLine();                         // GUEST_ACK hello-from-native
}
```

- 鐢熶骇浠ｇ爜瑕佹斁鍒?*鍚庡彴绾跨▼**锛屽苟涓斾袱涓柟鍚戦兘鍔?*閲嶈瘯**锛圴M 鍚姩/瀹㈡満 agent 鍚姩瀛樺湪鏃跺簭锛夛紱
- 瀹屾暣甯﹂噸璇曘€佷袱涓嚎绋嬨€乣LN_DEMO_RESULT` 鏃ュ織鐨勭増鏈細
  [`LinuxNativeBridgeDemo.java`](../../android/app/src/main/java/com/myapp/testionic/LinuxNativeBridgeDemo.java)銆?

### 12.5 iOS 鍘熺敓渚?

```swift
// 1) 瀹㈡満 -> 鍘熺敓锛氱洃鍚?127.0.0.1:29999锛堝鏈鸿繛 127.0.0.1:29999 浼氬埌杩欓噷锛?
var addr = sockaddr_in()
addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
addr.sin_family = sa_family_t(AF_INET)
addr.sin_port = in_port_t(29999).bigEndian
addr.sin_addr.s_addr = inet_addr("127.0.0.1")

let fd = socket(AF_INET, SOCK_STREAM, 0)
// bind(fd, ...); listen(fd, 8); let client = accept(fd, nil, nil)
// readLine(client) -> "GUEST_TO_NATIVE ..."; writeAll(client, "NATIVE_ACK ...\n")

// 2) 鍘熺敓 -> 瀹㈡満锛氳繛 127.0.0.1:28999锛堟彃浠?PortForwarder -> 瀹㈡満 19999锛?
// connect(fd2, ...); writeAll(fd2, "NATIVE_TO_GUEST hello-from-native\n")
// readLine(fd2) -> "GUEST_ACK hello-from-native"
```

- 瀹屾暣 BSD socket 鐗堟湰锛堝惈 `readLine`/`writeAll`/閲嶈瘯/`SIGPIPE` 澶勭悊锛夛細
  [`AppDelegate.swift`](../../ios/App/App/AppDelegate.swift) 鐨?`LinuxNativeBridgeDemo`锛?
- iOS 涓婂绔彁鍓嶅叧杩炴帴鏃?`send()` 鍙兘瑙﹀彂 `SIGPIPE`锛岀ず渚嬮噷 `signal(SIGPIPE, SIG_IGN)`锛?
- iOS 瀹㈡満 socket 灏辨槸瀹夸富 socket锛屾墍浠ュ鏈轰晶鐩戝惉鐨?`19999` 涓庡涓荤鍙ｆ槸鍚屼竴濂楀懡鍚嶇┖闂淬€?

### 12.6 棰勬湡缁撴灉

```
瀹㈡満鏃ュ織锛欸UEST_GOT [NATIVE_ACK hello-from-guest]
瀹㈡満鏂囦欢锛?tmp/ln-guest-ack.txt 鍐呭 NATIVE_ACK hello-from-guest
鍘熺敓鏃ュ織锛歡uest->native: GUEST_TO_NATIVE hello-from-guest  =>  NATIVE_ACK hello-from-guest
鍘熺敓鏃ュ織锛歯ative->guest: GUEST_ACK hello-from-native
鍘熺敓缁撴灉锛歀N_DEMO_RESULT {"ok":true,"nativeToGuest":"GUEST_ACK hello-from-native",
                          "guestToNative":"GUEST_TO_NATIVE hello-from-guest"}
```

涓よ竟閮芥嬁鍒颁簡瀵规柟杩斿洖鐨勫唴瀹癸細鍘熺敓鎷垮埌 `GUEST_ACK hello-from-native`锛屽鏈烘嬁鍒?
`NATIVE_ACK hello-from-guest`銆?

### 12.7 灞€闄愪笌娉ㄦ剰浜嬮」

1. **鍙敮鎸?TCP**锛涚鍙ｈ浆鍙戝彧缁戝涓?`127.0.0.1`锛屼笉浼氭毚闇插埌灞€鍩熺綉锛沀DP 涓嶆敮鎸併€?
2. **Android 瀹㈡満鏈嶅姟蹇呴』鐩戝惉 `10.0.2.15` 鎴栨墍鏈夊湴鍧€**锛坄0.0.0.0` / 鍙屾爤 `::`锛?
   BusyBox `nc -l` 榛樿灏辨槸 `::`锛夈€傚彧鐩戝惉 `127.0.0.1` 鏃?QEMU hostfwd 杩炰笉涓?
   锛?026-12-12 鐪熸満瀹炴祴锛夈€俰OS 涓よ€呯殕鍙€?
3. VM 蹇呴』宸茬粡 `start()`锛涚鍙ｈ浆鍙戣鍒欏彲浠ュ湪 `start()` 鍓嶈缃紝`stop()` 淇濈暀銆?
   `start()` 鎭㈠锛宍reset()` 娓呯┖銆傛渶澶?64 鏉★紙iOS 纭€э級锛宍hostPort 鈮?guestPort`銆?
4. **瀹㈡満灏忔湇鍔＄殑鐢熷懡鍛ㄦ湡**璺熺潃瀹㈡満璧帮細VM 閲嶅惎鍚庤閲嶆柊鍚姩锛涘彲浠ュ湪 `start()` 鍚庣敤
   `exec()` 鍚姩锛堢ず渚嬪仛娉曪級锛屾垨鎶婂畠鏀捐繘 rootfs 鐨?init 鑴氭湰銆?
5. **涓嶈鐢?`exec()` 褰撻珮棰?RPC**锛欰ndroid 绾?2s/娆′笖涓茶锛涙暟鎹潰鐢?TCP銆俙exec()` 閫傚悎
   鈥滀竴娆℃€у惎鍔ㄦ湇鍔?鏌ヨ鈥濓紝TCP 閫傚悎鎸佺画閫氫俊銆?
6. **瀹夊叏**锛氬涓荤殑 `127.0.0.1:hostPort` 鍜屽師鐢熺洃鍚鍙ｅ**鍚屼竴鍙拌澶囦笂鐨勫叾瀹?App** 鍙锛?
   鍘熺敓鐪嬪埌鐨勫绔湴鍧€涔熸槸 `127.0.0.1`锛屾棤娉曞尯鍒嗘槸瀹㈡満杩樻槸鍒殑 App銆?
   - 鐢?*闅忔満绔彛 + 鍗忚閲屽甫 token**锛?
   - 涓嶈鎶?`nc -e /bin/sh` 闀挎湡鎸傚湪鍥哄畾绔彛涓婏紙绀轰緥閲岀殑 `-e` 鍙槸娴嬭瘯鐢紝鐪熷疄鏈嶅姟搴斿彧璁ゅ浐瀹氬崗璁級銆?
7. **鎬ц兘**锛氬悓涓€杩炴帴鍐呮槸 ms 绾э紱姣忚捣涓€涓?`nc` 绾?300ms锛圓ndroid TCG fork锛夈€?
   澶ф枃浠?澶ф祦閲忎紭鍏堢敤鍏变韩鐩綍 `/mnt/host` 鎴栧垎鍧椼€?
8. **iOS 鐨?PortForwarder 鍙湁 host鈫抔uest**锛沢uest鈫抙ost 鐩存帴杩炲涓?loopback锛?
   娉ㄦ剰瀹㈡満鐩戝惉鐨勭鍙ｅ拰瀹夸富绔彛鏄悓涓€濂楀懡鍚嶇┖闂达紝閬垮厤鍐茬獊銆?
9. **`forwardPorts` 浠?Android**锛坕OS 蹇界暐瀹冿紝鐢?`setPortForward`锛夛紱
   `start({ forwardPorts: '28991:19991,28992:19992' })` 鐨勮鍒欑幇鍦ㄤ篃浼氳繘鍏ヨ鍒欒〃锛?
   `listPortForwards()` / `removePortForward()` 閮借兘鐪嬪埌/绠＄悊锛?026-12-12 淇锛夈€?
10. **涓嶉渶瑕佹柊澧炴彃浠?API**锛涗篃涓嶆秹鍙?LLM銆傗€渁gent鈥濆氨鏄鏈洪噷鐨勫皬鍔╂墜杩涚▼銆?

### 12.8 瀹炴祴璁板綍锛?026-12-12锛?

| 椤?| 缁撴灉 |
|---|---|
| Android 鐪熸満锛圧edmi K30S / Android 10 / arm64锛?| 鉁?鍘熺敓鈫掑鏈烘敹鍒?`GUEST_ACK hello-from-native`锛涘鏈衡啋鍘熺敓鏀跺埌 `NATIVE_ACK hello-from-guest`锛沗LN_DEMO_RESULT {"ok":true,...}` |
| 澶氱鍙ｏ紙Android 鐪熸満锛?| 鉁?`start({forwardPorts:'28991:19991,28992:19992'})` 涓ゆ潯閮藉湪 `listPortForwards()`锛涘垹 28991 杩斿洖 `{removed:1}` 涓旂湡鐨勬柇寮€锛涘啀鍒犺繑鍥?`{removed:0}` |
| 瀹㈡満鍙洃鍚?`10.0.2.15` | 鉁?hostfwd 鑳借繛锛涘鏈烘湰鏈鸿繛 `127.0.0.1:19990` 琚嫆锛堝彧鏈嶅姟 eth0锛?|
| 瀹㈡満鍙洃鍚?`127.0.0.1` | 鉂?hostfwd 杩炰笂鍚庢敹涓嶅埌鏁版嵁锛圦EMU 杩炵殑鏄?`10.0.2.15`锛?|
| 瀹夸富 Wi-Fi IP 杩炶浆鍙戠鍙?| 鉂?Connection refused锛堝彧缁?`127.0.0.1`锛屾湭鏆撮湶鍒板眬鍩熺綉锛?|
| Android x86_64 妯℃嫙鍣?| 鉂?涓嶉€傜敤锛歈EMU 寮曟搸鍙湁 arm64锛涙彃浠舵寜璁捐鎶?`UNSUPPORTED_DEVICE` |
| iOS CI锛堟ā鎷熷櫒锛孉lpine 3.25锛孏itHub Actions run `48981985241`锛?| 鉁?姝ラ `Run app in simulator...` 鍏ㄧ豢锛沗CHECKS` 12 椤瑰叏 true锛堝惈 `nativeBridge`锛夛紱`LN_DEMO_RESULT` 鏂█ `ok:true`锛堜袱涓柟鍚戦兘鎷垮埌瀵规柟鍥炲锛?|

## 13. 璁稿彲璇?

MIT銆俀EMU锛圙PLv2锛夈€丄lpine锛圡IT 绛夛級銆乮SH锛圙PLv3锛夌瓑绗笁鏂硅鍙瘉瑙佸悇涓婃父浠撳簱涓?
浠撳簱鏍圭洰褰曠殑璁稿彲璇佽鏄庛€?

