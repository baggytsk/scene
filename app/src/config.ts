/** 서버 주소. 시뮬레이터 · 웹 · 실기기(adb reverse)는 기본값, 터널을 쓸 때만 EXPO_PUBLIC_API_URL */
export const API_URL = (process.env.EXPO_PUBLIC_API_URL ?? 'http://localhost:8080').replace(/\/$/, '');

/** 서버가 앱 로그인 뒤 돌려보내는 주소 (서버 scene.auth.app-redirect-uri와 같다) */
export const APP_REDIRECT = 'scene://auth';
