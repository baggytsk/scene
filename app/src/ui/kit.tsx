import type { ReactNode } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, Text, TextInput, View, type TextInputProps } from 'react-native';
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

const styles = StyleSheet.create({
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
