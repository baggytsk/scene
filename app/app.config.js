// 설정은 app.json에 둔다(정식 앱 값). 여기서는 앱 변형과 레포 밖 파일 경로만 더한다.
//
// 앱 변형 APP_VARIANT: development(기본) · production
//   production  — 이름 SCENE · kr.co.thescene.app · scene://   (eas.json production 빌드가 켠다)
//   development — 이름 SCENE 개발 · com.baggytsk.scene.dev · scene-dev://
//   둘을 한 폰에 같이 설치하므로 주소 이름(scheme)도 나눈다. 같으면 로그인 복귀가 다른 앱으로 갈 수 있다.
//
// Android 푸시(FCM)용 google-services.json: GOOGLE_SERVICES_JSON, 없으면
//   ~/.config/scene/google-services.json(개발) · google-services.prod.json(정식)
//   EAS 정식 빌드는 EAS 환경 변수(production, 파일) GOOGLE_SERVICES_JSON — 없으면 Android 빌드를 멈춘다
//   (조용히 빠지면 정식 앱 Android 푸시만 안 온다)
// iOS 서명 팀: APPLE_TEAM_ID (prebuild가 ios/를 다시 만들어도 남게)
//
// 카카오톡 공유의 네이티브 앱 키: KAKAO_NATIVE_APP_KEY, 없으면 ~/.config/scene/kakao-native-app-key (글자만)
//   웹 빌드(build:web…)는 빈 값을 주어 뺀다: 설정이 통째로 웹 번들에 실린다
//   EAS 정식 빌드는 EAS 환경 변수(production) — 없으면 빌드를 멈춘다. 없는 개발 앱은 공유 버튼만 빠진다
//
// 공유 링크(link.thescene.co.kr/e · /c)를 앱이 바로 연다: 정식 앱에만 (서버 /.well-known 두 파일과 짝).
//   개발 앱은 확인할 도메인이 없어 공유 페이지의 '앱에서 열기'(scene-dev://)로 시험한다.
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const SHARE_HOST = 'link.thescene.co.kr';

const VARIANTS = {
  development: {
    name: 'SCENE 개발',
    scheme: 'scene-dev',
    id: 'com.baggytsk.scene.dev',
    googleServices: 'google-services.json',
  },
  production: { googleServices: 'google-services.prod.json' },
};

function kakaoNativeAppKey() {
  // 빈 값이면 일부러 뺀 것이다 (웹 빌드): 파일도 보지 않는다
  if (process.env.KAKAO_NATIVE_APP_KEY !== undefined) return process.env.KAKAO_NATIVE_APP_KEY || undefined;
  const file = path.join(os.homedir(), '.config', 'scene', 'kakao-native-app-key');
  return fs.existsSync(file) ? fs.readFileSync(file, 'utf8').trim() : undefined;
}

module.exports = ({ config }) => {
  const variantName = process.env.APP_VARIANT ?? 'development';
  const variant = VARIANTS[variantName];
  if (!variant) {
    throw new Error(`APP_VARIANT는 development · production 중 하나: ${variantName}`);
  }
  if (variant.id) {
    config = {
      ...config,
      name: variant.name,
      scheme: variant.scheme,
      ios: { ...config.ios, bundleIdentifier: variant.id },
      android: { ...config.android, package: variant.id },
    };
  }
  if (variantName === 'production') {
    config = {
      ...config,
      ios: { ...config.ios, associatedDomains: [`applinks:${SHARE_HOST}`] },
      android: {
        ...config.android,
        intentFilters: [
          {
            action: 'VIEW',
            autoVerify: true,
            data: ['/e/', '/c/'].map((pathPrefix) => ({ scheme: 'https', host: SHARE_HOST, pathPrefix })),
            category: ['BROWSABLE', 'DEFAULT'],
          },
        ],
      },
    };
  }
  if (process.env.APPLE_TEAM_ID) {
    config = { ...config, ios: { ...config.ios, appleTeamId: process.env.APPLE_TEAM_ID } };
  }
  const kakaoKey = kakaoNativeAppKey();
  if (kakaoKey) {
    config = {
      ...config,
      plugins: [
        ...config.plugins,
        './withKakaoMaven.js',
        [
          '@react-native-kakao/core',
          // 카카오톡에서 앱을 여는 길은 쓰지 않는다 (공유 링크는 우리 페이지로 연다)
          { nativeAppKey: kakaoKey, android: { forwardKakaoLinkIntentFilterToMainActivity: false }, ios: { handleKakaoOpenUrl: false } },
        ],
      ],
      extra: { ...config.extra, kakaoNativeAppKey: kakaoKey },
    };
  } else if (variantName === 'production' && process.env.EAS_BUILD_PLATFORM) {
    throw new Error('정식 빌드에 카카오 네이티브 앱 키가 없습니다: EAS 환경 변수 KAKAO_NATIVE_APP_KEY(production)');
  }
  const file =
    process.env.GOOGLE_SERVICES_JSON ?? path.join(os.homedir(), '.config', 'scene', variant.googleServices);
  if (!fs.existsSync(file)) {
    if (variantName === 'production' && process.env.EAS_BUILD_PLATFORM === 'android') {
      throw new Error('정식 Android 빌드에 google-services.json이 없습니다: EAS 환경 변수 GOOGLE_SERVICES_JSON(production)');
    }
    return config;
  }
  return { ...config, android: { ...config.android, googleServicesFile: file } };
};
