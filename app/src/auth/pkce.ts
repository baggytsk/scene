import * as Crypto from 'expo-crypto';

/** 32바이트 무작위 값, base64url 43자 (카카오 PKCE verifier · 애플 nonce의 원래 값) */
export const randomValue = () => base64url(Crypto.getRandomBytes(32));

/** SHA-256을 base64url로. 서버의 Pkce.challenge와 같은 값 */
export async function sha256(value: string): Promise<string> {
  return base64url(new Uint8Array(await Crypto.digest(Crypto.CryptoDigestAlgorithm.SHA256, new TextEncoder().encode(value))));
}

function base64url(bytes: Uint8Array): string {
  let binary = '';
  bytes.forEach((b) => {
    binary += String.fromCharCode(b);
  });
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
