import Constants from 'expo-constants';

/** 서버 주소. 시뮬레이터 · 웹 · 실기기(adb reverse)는 기본값, 터널을 쓸 때만 EXPO_PUBLIC_API_URL */
export const API_URL = (process.env.EXPO_PUBLIC_API_URL ?? 'http://localhost:8080').replace(/\/$/, '');

/** 앱 주소 이름. 정식 scene · 개발 빌드 scene-dev (app.config.js) */
export const APP_SCHEME = (Constants.expoConfig?.scheme as string | undefined) ?? 'scene';

/** 서버가 앱 로그인 뒤 돌려보내는 주소 (서버 scene.auth.app-redirect-uri와 같다) */
export const APP_REDIRECT = `${APP_SCHEME}://auth`;
