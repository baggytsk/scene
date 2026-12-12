// 설정은 app.json에 둔다(정식 앱 값). 여기서는 앱 변형과 레포 밖 파일 경로만 더한다.
//
// 앱 변형 APP_VARIANT: development(기본) · production
//   production  — 이름 SCENE · kr.co.thescene.app · scene://   (eas.json production 빌드가 켠다)
//   development — 이름 SCENE 개발 · com.baggytsk.scene.dev · scene-dev://
//   둘을 한 폰에 같이 설치하므로 주소 이름(scheme)도 나눈다. 같으면 로그인 복귀가 다른 앱으로 갈 수 있다.
//
// Android 푸시(FCM)용 google-services.json: GOOGLE_SERVICES_JSON, 없으면
//   ~/.config/scene/google-services.json(개발) · google-services.prod.json(정식)
// iOS 서명 팀: APPLE_TEAM_ID (prebuild가 ios/를 다시 만들어도 남게)
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const VARIANTS = {
  development: {
    name: 'SCENE 개발',
    scheme: 'scene-dev',
    id: 'com.baggytsk.scene.dev',
    googleServices: 'google-services.json',
  },
  production: { googleServices: 'google-services.prod.json' },
};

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
  if (process.env.APPLE_TEAM_ID) {
    config = { ...config, ios: { ...config.ios, appleTeamId: process.env.APPLE_TEAM_ID } };
  }
  const file =
    process.env.GOOGLE_SERVICES_JSON ?? path.join(os.homedir(), '.config', 'scene', variant.googleServices);
  if (!fs.existsSync(file)) {
    return config;
  }
  return { ...config, android: { ...config.android, googleServicesFile: file } };
};
