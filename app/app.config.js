// 설정은 app.json에 둔다. 여기서는 레포 밖에 두는 파일 경로만 더한다.
// Android 푸시(FCM)용 google-services.json: GOOGLE_SERVICES_JSON, 없으면 ~/.config/scene/google-services.json
// iOS 서명 팀: APPLE_TEAM_ID (prebuild가 ios/를 다시 만들어도 남게)
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

module.exports = ({ config }) => {
  if (process.env.APPLE_TEAM_ID) {
    config = { ...config, ios: { ...config.ios, appleTeamId: process.env.APPLE_TEAM_ID } };
  }
  const file = process.env.GOOGLE_SERVICES_JSON ?? path.join(os.homedir(), '.config', 'scene', 'google-services.json');
  if (!fs.existsSync(file)) {
    return config;
  }
  return { ...config, android: { ...config.android, googleServicesFile: file } };
};
