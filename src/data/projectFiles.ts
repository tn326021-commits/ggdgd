import settingsGradle from '../../android-project/settings.gradle?raw';
import rootBuildGradle from '../../android-project/build.gradle?raw';
import gradleProperties from '../../android-project/gradle.properties?raw';
import appBuildGradle from '../../android-project/app/build.gradle?raw';
import proguardRules from '../../android-project/app/proguard-rules.pro?raw';
import androidManifest from '../../android-project/app/src/main/AndroidManifest.xml?raw';

import mainActivityJava from '../../android-project/app/src/main/java/com/proxy/injector/MainActivity.java?raw';
import pairingServiceJava from '../../android-project/app/src/main/java/com/proxy/injector/service/PairingService.java?raw';
import adbInjectorJava from '../../android-project/app/src/main/java/com/proxy/injector/injector/AdbInjector.java?raw';
import safInjectorJava from '../../android-project/app/src/main/java/com/proxy/injector/injector/SafInjector.java?raw';
import adbKeyManagerJava from '../../android-project/app/src/main/java/com/proxy/injector/util/AdbKeyManager.java?raw';
import logConsoleJava from '../../android-project/app/src/main/java/com/proxy/injector/util/LogConsole.java?raw';

import activityMainXml from '../../android-project/app/src/main/res/layout/activity_main.xml?raw';
import colorsXml from '../../android-project/app/src/main/res/values/colors.xml?raw';
import stringsXml from '../../android-project/app/src/main/res/values/strings.xml?raw';
import themesXml from '../../android-project/app/src/main/res/values/themes.xml?raw';
import bgStatusPanelXml from '../../android-project/app/src/main/res/drawable/bg_status_panel.xml?raw';
import bgAdbPillXml from '../../android-project/app/src/main/res/drawable/bg_adb_pill.xml?raw';
import dotGreenXml from '../../android-project/app/src/main/res/drawable/dot_green.xml?raw';
import dotRedXml from '../../android-project/app/src/main/res/drawable/dot_red.xml?raw';
import btnInjectOutlineXml from '../../android-project/app/src/main/res/drawable/btn_inject_outline.xml?raw';
import btnResetOutlineXml from '../../android-project/app/src/main/res/drawable/btn_reset_outline.xml?raw';
import btnLaunchSolidXml from '../../android-project/app/src/main/res/drawable/btn_launch_solid.xml?raw';
import bgGrantChipXml from '../../android-project/app/src/main/res/drawable/bg_grant_chip.xml?raw';
import bgConsolePanelXml from '../../android-project/app/src/main/res/drawable/bg_console_panel.xml?raw';

export interface ProjectFile {
  path: string;
  label: string;
  category: 'java' | 'manifest' | 'layout' | 'resources' | 'gradle';
  content: string;
}

export const ANDROID_PROJECT_FILES: ProjectFile[] = [
  {
    path: 'app/src/main/java/com/proxy/injector/MainActivity.java',
    label: 'MainActivity.java',
    category: 'java',
    content: mainActivityJava,
  },
  {
    path: 'app/src/main/java/com/proxy/injector/service/PairingService.java',
    label: 'PairingService.java',
    category: 'java',
    content: pairingServiceJava,
  },
  {
    path: 'app/src/main/java/com/proxy/injector/injector/AdbInjector.java',
    label: 'AdbInjector.java',
    category: 'java',
    content: adbInjectorJava,
  },
  {
    path: 'app/src/main/java/com/proxy/injector/injector/SafInjector.java',
    label: 'SafInjector.java',
    category: 'java',
    content: safInjectorJava,
  },
  {
    path: 'app/src/main/java/com/proxy/injector/util/AdbKeyManager.java',
    label: 'AdbKeyManager.java',
    category: 'java',
    content: adbKeyManagerJava,
  },
  {
    path: 'app/src/main/java/com/proxy/injector/util/LogConsole.java',
    label: 'LogConsole.java',
    category: 'java',
    content: logConsoleJava,
  },
  {
    path: 'app/src/main/AndroidManifest.xml',
    label: 'AndroidManifest.xml',
    category: 'manifest',
    content: androidManifest,
  },
  {
    path: 'app/src/main/res/layout/activity_main.xml',
    label: 'activity_main.xml',
    category: 'layout',
    content: activityMainXml,
  },
  {
    path: 'app/src/main/res/values/colors.xml',
    label: 'colors.xml',
    category: 'resources',
    content: colorsXml,
  },
  {
    path: 'app/src/main/res/values/strings.xml',
    label: 'strings.xml',
    category: 'resources',
    content: stringsXml,
  },
  {
    path: 'app/src/main/res/values/themes.xml',
    label: 'themes.xml',
    category: 'resources',
    content: themesXml,
  },
  {
    path: 'app/src/main/res/drawable/bg_status_panel.xml',
    label: 'bg_status_panel.xml',
    category: 'resources',
    content: bgStatusPanelXml,
  },
  {
    path: 'app/src/main/res/drawable/bg_adb_pill.xml',
    label: 'bg_adb_pill.xml',
    category: 'resources',
    content: bgAdbPillXml,
  },
  {
    path: 'app/src/main/res/drawable/dot_green.xml',
    label: 'dot_green.xml',
    category: 'resources',
    content: dotGreenXml,
  },
  {
    path: 'app/src/main/res/drawable/dot_red.xml',
    label: 'dot_red.xml',
    category: 'resources',
    content: dotRedXml,
  },
  {
    path: 'app/src/main/res/drawable/btn_inject_outline.xml',
    label: 'btn_inject_outline.xml',
    category: 'resources',
    content: btnInjectOutlineXml,
  },
  {
    path: 'app/src/main/res/drawable/btn_reset_outline.xml',
    label: 'btn_reset_outline.xml',
    category: 'resources',
    content: btnResetOutlineXml,
  },
  {
    path: 'app/src/main/res/drawable/btn_launch_solid.xml',
    label: 'btn_launch_solid.xml',
    category: 'resources',
    content: btnLaunchSolidXml,
  },
  {
    path: 'app/src/main/res/drawable/bg_grant_chip.xml',
    label: 'bg_grant_chip.xml',
    category: 'resources',
    content: bgGrantChipXml,
  },
  {
    path: 'app/src/main/res/drawable/bg_console_panel.xml',
    label: 'bg_console_panel.xml',
    category: 'resources',
    content: bgConsolePanelXml,
  },
  {
    path: 'app/build.gradle',
    label: 'app/build.gradle',
    category: 'gradle',
    content: appBuildGradle,
  },
  {
    path: 'app/proguard-rules.pro',
    label: 'proguard-rules.pro',
    category: 'gradle',
    content: proguardRules,
  },
  {
    path: 'build.gradle',
    label: 'build.gradle',
    category: 'gradle',
    content: rootBuildGradle,
  },
  {
    path: 'settings.gradle',
    label: 'settings.gradle',
    category: 'gradle',
    content: settingsGradle,
  },
  {
    path: 'gradle.properties',
    label: 'gradle.properties',
    category: 'gradle',
    content: gradleProperties,
  },
];

export interface PayloadAssetSpec {
  fileName: string;
  publicUrl: string;
  destPath: string;
  sizeBytes: number;
  role: string;
}

export const PAYLOAD_ASSETS: PayloadAssetSpec[] = [
  {
    fileName: 'Assembly-CSharp-patch.bytes',
    publicUrl: '/assets/aistudio/Assembly-CSharp-patch.bytes_ef38c5e4.txt',
    destPath: 'app/src/main/assets/Assembly-CSharp-patch.bytes',
    sizeBytes: 10153,
    role: 'ILFix bytecode patch',
  },
  {
    fileName: 'localConfig.json',
    publicUrl: '/assets/aistudio/localConfig_3e5c4915.json',
    destPath: 'app/src/main/assets/localConfig.json',
    sizeBytes: 22,
    role: 'testCodePatch flag',
  },
  {
    fileName: 'auth.txt',
    publicUrl: '/assets/aistudio/auth_eab35da3.txt',
    destPath: 'app/src/main/assets/auth.txt',
    sizeBytes: 221,
    role: 'Auth payload asset',
  },
  {
    fileName: 'ffrtc_log.txt',
    publicUrl: '/assets/aistudio/ffrtc_log_eb185928.txt',
    destPath: 'app/src/main/assets/ffrtc_log.txt',
    sizeBytes: 172791,
    role: 'Runtime log payload',
  },
];

export const TOTAL_BUNDLE_BYTES = PAYLOAD_ASSETS.reduce((sum, item) => sum + item.sizeBytes, 0);
export const PATCH_ASSET_PUBLIC_URL = PAYLOAD_ASSETS[0].publicUrl;
export const PATCH_ASSET_DEST_PATH = PAYLOAD_ASSETS[0].destPath;
