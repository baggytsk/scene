import * as AppleAuthentication from 'expo-apple-authentication';
import { router } from 'expo-router';
import * as SecureStore from 'expo-secure-store';
import { useEffect } from 'react';
import { AppState, Image } from 'react-native';
import { api } from '../api/client';
import { messageOf, apiError } from '../api/errors';
import { forgetMember } from '../queryClient';
import { Button, notify } from '../ui/kit';
import { size } from '../ui/tokens';
import { finishLogin } from './finishLogin';
import { forgetReturn } from './returnTo';
import { randomValue, sha256 } from './pkce';
import { APPLE_USER_KEY, hasStoredRefresh, logout } from './tokens';

const FAILED = '로그인하지 못했어요. 다시 해 주세요.';

/** 애플이 준 로고 파일. 나눠 줄 수 없어 공개 저장소에 없다 (assets/apple/README.md) */
const BLACK_LOGO = require('../../assets/apple/signin-black.png');
const WHITE_LOGO = require('../../assets/apple/signin-white.png');

/** Apple 규정대로 직접 그린 버튼. 로고 줄 · 글자 크기 · 높이를 다른 로그인 버튼과 맞춘다 */
export function AppleButton({ onPress, busy, disabled, stage }: { onPress: () => void; busy?: boolean; disabled?: boolean; /** 검은 바탕 위 */ stage?: boolean }) {
  return <Button variant={stage ? 'appleStage' : 'apple'} label="Apple로 로그인" logo={<Image source={stage ? BLACK_LOGO : WHITE_LOGO} accessible={false} style={{ width: 34, height: size.buttonLogin }} />} onPress={onPress} busy={busy} disabled={disabled} />;
}

/**
 * 아이폰의 애플 로그인 창 → ID 토큰 → 서버. 이름 · 이메일은 요청하지 않는다.
 * 애플에는 무작위 값의 SHA-256만 넘기고 서버에 원래 값을 보내, 이 폰이 방금 받은 토큰인지 서버가 확인한다.
 */
export async function startAppleLogin(): Promise<string | undefined> {
  const nonce = randomValue();
  let credential: AppleAuthentication.AppleAuthenticationCredential;
  try {
    credential = await AppleAuthentication.signInAsync({ nonce: await sha256(nonce) });
  } catch (e) {
    return (e as { code?: string }).code === 'ERR_REQUEST_CANCELED' ? undefined : FAILED;
  }
  if (!credential.identityToken) {
    return FAILED;
  }
  try {
    const { data, error, response } = await api.POST('/auth/apple/token', {
      body: { identityToken: credential.identityToken, nonce, choosesWithdrawal: true },
    });
    if (!data) {
      return response.status === 401 ? FAILED : messageOf(apiError(error, response));
    }
    await finishLogin(data, credential.user);
    return undefined;
  } catch {
    return '서버에 연결하지 못했어요. 잠시 뒤 다시 해 주세요.';
  }
}

/**
 * 탈퇴할 때 본인인지 확인하고 애플 연결을 끊을 일회용 코드 (5분). 애플 확인 창을 다시 띄워 받는다.
 * 창을 닫으면 'CANCELED', 받지 못하면 없음. 둘 다 탈퇴하지 않는다
 */
export async function appleWithdrawalCode(): Promise<string | 'CANCELED' | undefined> {
  try {
    return (await AppleAuthentication.signInAsync()).authorizationCode ?? undefined;
  } catch (e) {
    return (e as { code?: string }).code === 'ERR_REQUEST_CANCELED' ? 'CANCELED' : undefined;
  }
}

/**
 * 아이폰 설정에서 SCENE의 애플 연결을 끊었으면 이 폰에서 로그아웃한다 (계정은 그대로, 다시 로그인하면 같은 계정).
 * 앱을 켤 때 · 다시 볼 때 · 끊는 순간에 확인한다. 확인하지 못하면 그대로 둔다 (시뮬레이터는 언제나 확인 실패).
 */
export function AppleBridge() {
  useEffect(() => {
    void check();
    const revoked = AppleAuthentication.addRevokeListener(() => void check());
    const shown = AppState.addEventListener('change', (state) => {
      if (state === 'active') {
        void check();
      }
    });
    return () => {
      revoked.remove();
      shown.remove();
    };
  }, []);
  return null;
}

let checking = false;

async function check() {
  if (checking) {
    return;
  }
  checking = true;
  try {
    const user = await SecureStore.getItemAsync(APPLE_USER_KEY);
    if (!user || !(await hasStoredRefresh())) {
      return;
    }
    const state = await AppleAuthentication.getCredentialStateAsync(user);
    if (state !== AppleAuthentication.AppleAuthenticationCredentialState.REVOKED) {
      return;
    }
    forgetReturn();
    await logout();
    router.replace('/login');
    forgetMember();
    notify('로그아웃했어요', 'iPhone 설정에서 Apple 연결이 끊겼어요. 다시 로그인하면 쓰던 계정으로 이어져요.');
  } catch {
    // 네트워크가 없거나 시뮬레이터
  } finally {
    checking = false;
  }
}
