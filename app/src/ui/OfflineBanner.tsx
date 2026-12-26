import { useQueryClient } from '@tanstack/react-query';
import { useCallback, useEffect, useState } from 'react';
import { ActivityIndicator, AppState, Pressable, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { failed, reached, useConnection } from '../api/connection';
import { API_URL } from '../config';
import { clockLabel } from '../reservation/seoul';
import { Text } from './kit';
import { color, space, type } from './tokens';

/** 연결이 끊기면 화면 위에 나오는 줄. 이미 읽은 내용은 그대로 두고, 다시 이어지면 보고 있는 것을 다시 읽는다 */
export function OfflineBanner() {
  const { lost, lastAt } = useConnection();
  const client = useQueryClient();
  const { top } = useSafeAreaInsets();
  const [busy, setBusy] = useState(false);

  const retry = useCallback(async () => {
    setBusy(true);
    try {
      await fetch(`${API_URL}/app/minimum-version`);
      reached();
      void client.invalidateQueries();
    } catch (e) {
      failed(e);
    } finally {
      setBusy(false);
    }
  }, [client]);

  useEffect(() => {
    if (!lost) return;
    const back = AppState.addEventListener('change', (state) => {
      if (state === 'active') void retry();
    });
    return () => back.remove();
  }, [lost, retry]);

  if (!lost) return null;
  return (
    // 시계가 있는 자리는 흰 바탕으로 둔다 (시계 글자가 검어서 검은 줄 위에서는 안 보인다)
    <View accessibilityRole="alert" style={{ paddingTop: top, backgroundColor: color.bg }}>
      <View style={styles.bar}>
        <Text style={[type.rowSub, styles.text]}>{`연결이 끊겼어요${lastAt ? `, ${clockLabel(new Date(lastAt).toISOString())} 기준 내용` : ''}`}</Text>
        <Pressable accessibilityRole="button" accessibilityState={{ busy }} disabled={busy} hitSlop={10} onPress={retry}>
          {busy ? <ActivityIndicator color={color.onPrimary} /> : <Text style={[type.bodyStrong, { color: color.onPrimary }]}>다시 연결하기</Text>}
        </Pressable>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  bar: { flexDirection: 'row', alignItems: 'center', gap: space.md, paddingHorizontal: space.page, paddingVertical: space.sm, backgroundColor: color.primary },
  text: { flex: 1, color: color.onPrimary },
});
