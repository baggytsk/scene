import * as Application from 'expo-application';
import { useEffect, useState } from 'react';
import { AppState, Linking, Modal, Platform, View } from 'react-native';
import type { components } from '../api/schema';
import { API_URL } from '../config';
import { Button, Text, notify } from '../ui/kit';
import { color, space, type } from '../ui/tokens';

/** 이 안에 답이 없으면 막지 않는다 */
const WAIT_MS = 3000;

/** 업데이트할 주소. 지금 앱을 써도 되면 null. 답을 못 받으면 던진다 */
async function updateUrl(): Promise<string | null> {
  const stop = new AbortController();
  const timer = setTimeout(() => stop.abort(), WAIT_MS);
  try {
    // 로그인을 기다리지 않게 authFetch를 거치지 않는다
    const response = await fetch(`${API_URL}/app/minimum-version`, { signal: stop.signal });
    if (!response.ok) throw new Error(`${response.status}`);
    const minimum = ((await response.json()) as components['schemas']['MinimumVersion'])[Platform.OS === 'ios' ? 'ios' : 'android'];
    // 번호를 모르면 NaN이라 막지 않는다
    return minimum && Number(Application.nativeBuildVersion ?? undefined) < minimum.minBuild ? minimum.updateUrl : null;
  } finally {
    clearTimeout(timer);
  }
}

/** 강제 업데이트. 새로 켤 때 한 번 보고, 쓰는 도중에는 막지 않는다. 막힌 뒤에는 앱으로 돌아올 때마다 다시 본다 */
export function UpdateGate() {
  const [url, setUrl] = useState<string | null>(null);
  const [checking, setChecking] = useState(false);
  const blocked = url !== null;

  useEffect(() => {
    updateUrl().then(setUrl, () => undefined);
  }, []);
  useEffect(() => {
    if (!blocked) return;
    const change = AppState.addEventListener('change', (state) => {
      if (state === 'active') updateUrl().then(setUrl, () => undefined);
    });
    return () => change.remove();
  }, [blocked]);

  if (url === null) return null;
  const again = async () => {
    setChecking(true);
    try {
      setUrl(await updateUrl());
    } catch {
      notify('확인하지 못했어요', '인터넷 연결을 확인하고 다시 해 주세요.');
    } finally {
      setChecking(false);
    }
  };
  return (
    <Modal visible animationType="none" onRequestClose={() => undefined}>
      <View style={{ flex: 1, paddingHorizontal: space.page, paddingBottom: space.xxl, backgroundColor: color.bg }}>
        <View style={{ flex: 1, alignItems: 'center', justifyContent: 'center', gap: space.sm }}>
          <Text style={[type.logo, { paddingBottom: space.lg }]}>SCENE.</Text>
          <Text accessibilityRole="header" style={type.title}>
            업데이트가 필요해요
          </Text>
          <Text style={[type.prose, { color: color.sub, textAlign: 'center' }]}>새 버전이 나왔어요. 업데이트하면 이어서 쓸 수 있어요.</Text>
        </View>
        <View style={{ gap: space.sm }}>
          <Button label="업데이트하기" onPress={() => void Linking.openURL(url).catch(() => notify('링크를 열지 못했어요', url))} />
          <Button variant="plain" label="다시 확인" onPress={again} busy={checking} />
        </View>
      </View>
    </Modal>
  );
}
