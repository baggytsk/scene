import { router } from 'expo-router';
import { useEffect, useState, type ReactNode } from 'react';
import { ActivityIndicator, Alert, Platform, Pressable, StyleSheet, Text, TextInput, View, type TextInputProps } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

/** 흑백 기본 부품. 색 · 글꼴은 디자인 방향(태경)이 나오면 여기서만 바꾼다 */
export const colors = { text: '#181818', sub: '#6B6B6B', line: '#E2E2E2', bg: '#FFFFFF', error: '#C62828', kakao: '#FEE500' };

export function Screen({ children }: { children: ReactNode }) {
  return (
    <SafeAreaView style={styles.screen}>
      <View style={styles.body}>{children}</View>
    </SafeAreaView>
  );
}

export function Title({ children }: { children: ReactNode }) {
  return <Text style={styles.title}>{children}</Text>;
}

export function Sub({ children }: { children: ReactNode }) {
  return <Text style={styles.sub}>{children}</Text>;
}

export function ErrorText({ children }: { children?: ReactNode }) {
  return children ? <Text style={styles.error}>{children}</Text> : null;
}

export function Button({
  label,
  onPress,
  disabled,
  busy,
  variant = 'primary',
}: {
  label: string;
  onPress: () => void;
  disabled?: boolean;
  busy?: boolean;
  variant?: 'primary' | 'kakao' | 'plain';
}) {
  const off = disabled || busy;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ disabled: off, busy }}
      onPress={off ? undefined : onPress}
      style={[styles.button, styles[variant], off && styles.off]}
    >
      {busy ? <ActivityIndicator /> : <Text style={[styles.buttonText, variant === 'primary' && styles.onDark]}>{label}</Text>}
    </Pressable>
  );
}

export function Field({ label, error, hint, ...input }: TextInputProps & { label: string; error?: string; hint?: string }) {
  return (
    <View style={styles.field}>
      <Text style={styles.label}>{label}</Text>
      <TextInput style={[styles.input, error ? styles.inputError : null]} accessibilityLabel={label} {...input} />
      {error ? <Text style={styles.error}>{error}</Text> : hint ? <Text style={styles.hint}>{hint}</Text> : null}
    </View>
  );
}

export function Check({ label, checked, onToggle, right }: { label: string; checked: boolean; onToggle: () => void; right?: ReactNode }) {
  return (
    <View style={styles.checkRow}>
      <Pressable accessibilityRole="checkbox" accessibilityState={{ checked }} onPress={onToggle} style={styles.checkHit}>
        <View style={[styles.box, checked && styles.boxOn]}>{checked ? <Text style={styles.onDark}>✓</Text> : null}</View>
        <Text style={styles.checkLabel}>{label}</Text>
      </Pressable>
      {right}
    </View>
  );
}

export function Loading() {
  return (
    <View style={styles.center}>
      <ActivityIndicator />
    </View>
  );
}

/** 뒤로 가기. 주소로 바로 들어와 뒤가 없으면 홈으로 */
export function goBack() {
  if (router.canGoBack()) {
    router.back();
  } else {
    router.replace('/home');
  }
}

export function Header({ title, right, back = true }: { title: string; right?: ReactNode; back?: boolean }) {
  return (
    <View style={styles.header}>
      {back ? (
        <Pressable accessibilityRole="button" accessibilityLabel="뒤로" onPress={goBack} hitSlop={12}>
          <Text style={styles.headerBack}>‹</Text>
        </Pressable>
      ) : null}
      <Text style={styles.headerTitle} numberOfLines={1}>
        {title}
      </Text>
      {right}
    </View>
  );
}

/** 목록 한 줄 */
export function Row({ title, sub, right, onPress }: { title: string; sub?: string; right?: ReactNode; onPress?: () => void }) {
  return (
    <Pressable accessibilityRole={onPress ? 'button' : undefined} onPress={onPress} style={styles.row} disabled={!onPress}>
      <View style={{ flex: 1, gap: 2 }}>
        <Text style={styles.rowTitle} numberOfLines={1}>
          {title}
        </Text>
        {sub ? (
          <Text style={styles.hint} numberOfLines={1}>
            {sub}
          </Text>
        ) : null}
      </View>
      {right ?? (onPress ? <Text style={styles.sub}>›</Text> : null)}
    </Pressable>
  );
}

/** 고르기 칩 */
export function Chip({ label, on, onPress, disabled }: { label: string; on?: boolean; onPress?: () => void; disabled?: boolean }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ selected: on, disabled }}
      onPress={disabled ? undefined : onPress}
      style={[styles.chip, on && styles.chipOn, disabled && styles.off]}
    >
      <Text style={[styles.chipText, on && styles.onDark]}>{label}</Text>
    </Pressable>
  );
}

export function Empty({ children }: { children: ReactNode }) {
  return <Text style={[styles.sub, { textAlign: 'center', paddingVertical: 24 }]}>{children}</Text>;
}

/** 확인 창. 웹은 Alert가 아무것도 하지 않아 window.confirm */
export function confirm(title: string, message: string, ok = '확인'): Promise<boolean> {
  if (Platform.OS === 'web') {
    return Promise.resolve(window.confirm(`${title}\n\n${message}`));
  }
  return new Promise((resolve) =>
    Alert.alert(title, message, [
      { text: '취소', style: 'cancel', onPress: () => resolve(false) },
      { text: ok, style: 'destructive', onPress: () => resolve(true) },
    ]),
  );
}

/** 한 줄 알림 (웹은 window.alert) */
export function notify(title: string, message?: string) {
  if (Platform.OS === 'web') {
    window.alert(message ? `${title}\n\n${message}` : title);
  } else {
    Alert.alert(title, message);
  }
}

/** 입력이 멈춘 뒤 값 */
export function useDebounced<T>(value: T, ms = 300): T {
  const [settled, setSettled] = useState(value);
  useEffect(() => {
    const timer = setTimeout(() => setSettled(value), ms);
    return () => clearTimeout(timer);
  }, [value, ms]);
  return settled;
}

const styles = StyleSheet.create({
  header: { flexDirection: 'row', alignItems: 'center', gap: 12, minHeight: 44 },
  headerBack: { fontSize: 32, lineHeight: 34, color: colors.text, paddingRight: 4 },
  headerTitle: { flex: 1, fontSize: 18, fontWeight: '700', color: colors.text },
  row: { flexDirection: 'row', alignItems: 'center', gap: 12, paddingVertical: 12, borderBottomWidth: 1, borderBottomColor: colors.line },
  rowTitle: { fontSize: 16, color: colors.text },
  chip: { paddingHorizontal: 12, height: 34, borderRadius: 17, borderWidth: 1, borderColor: colors.line, justifyContent: 'center' },
  chipOn: { backgroundColor: colors.text, borderColor: colors.text },
  chipText: { fontSize: 14, color: colors.text },
  screen: { flex: 1, backgroundColor: colors.bg },
  body: { flex: 1, padding: 24, gap: 16, maxWidth: 480, width: '100%', alignSelf: 'center' },
  center: { flex: 1, alignItems: 'center', justifyContent: 'center' },
  title: { fontSize: 24, fontWeight: '700', color: colors.text },
  sub: { fontSize: 15, color: colors.sub },
  error: { fontSize: 13, color: colors.error },
  hint: { fontSize: 12, color: colors.sub },
  button: { height: 52, borderRadius: 10, alignItems: 'center', justifyContent: 'center', paddingHorizontal: 16 },
  primary: { backgroundColor: colors.text },
  kakao: { backgroundColor: colors.kakao },
  plain: { backgroundColor: 'transparent' },
  off: { opacity: 0.4 },
  buttonText: { fontSize: 16, fontWeight: '600', color: colors.text },
  onDark: { color: '#FFFFFF' },
  field: { gap: 6 },
  label: { fontSize: 14, fontWeight: '600', color: colors.text },
  input: { height: 48, borderWidth: 1, borderColor: colors.line, borderRadius: 8, paddingHorizontal: 12, fontSize: 16, color: colors.text },
  inputError: { borderColor: colors.error },
  checkRow: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', minHeight: 44 },
  checkHit: { flexDirection: 'row', alignItems: 'center', gap: 10, flexShrink: 1 },
  box: { width: 22, height: 22, borderRadius: 4, borderWidth: 1, borderColor: colors.text, alignItems: 'center', justifyContent: 'center' },
  boxOn: { backgroundColor: colors.text },
  checkLabel: { fontSize: 15, color: colors.text, flexShrink: 1 },
});

/** 서버 시각(UTC)을 기기 시간대의 '12.11' · '12.11 20:41'로 */
export function shortDate(iso: string, time = false): string {
  const d = new Date(iso);
  const date = `${d.getMonth() + 1}.${d.getDate()}`;
  if (!time) return date;
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}
