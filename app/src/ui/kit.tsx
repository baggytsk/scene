import Feather from '@expo/vector-icons/Feather';
import { router, type Href } from 'expo-router';
import { useEffect, useState, type ComponentProps, type ReactNode } from 'react';
import {
  ActivityIndicator,
  Alert,
  Image,
  KeyboardAvoidingView,
  Modal,
  Platform,
  Pressable,
  Text as RNText,
  TextInput as RNTextInput,
  StyleSheet,
  View,
  type TextInputProps,
  type TextProps,
  type TextStyle,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { color, fontFor, radius, size, space, type } from './tokens';

/**
 * 공통 부품. 색 · 크기는 tokens.ts에만 있고, 모양(그레이스케일 화면 12/23)은 여기서만 바꾼다.
 * 화면은 react-native의 Text · TextInput 대신 여기 Text · TextInput을 쓴다 (Pretendard를 붙이려고).
 */

/** 웹은 브라우저가 한다. Android는 화면이 끝까지 그려져(edge-to-edge) adjustResize가 자리를 줄여 주지 않는다 */
const AVOID_KEYBOARD = Platform.OS === 'web' ? undefined : 'padding';

/** Pretendard를 붙인 Text. 스타일의 fontWeight는 굵기에 맞는 글꼴 이름으로 바꾼다 */
export function Text({ style, ...props }: TextProps) {
  const { fontWeight, ...own }: TextStyle = StyleSheet.flatten(style) ?? {};
  const merged: TextStyle = {
    ...type.body,
    color: color.text,
    ...own,
    ...(own.fontSize !== undefined && own.lineHeight === undefined ? { lineHeight: Math.round(own.fontSize * 1.4) } : null),
    ...(fontWeight !== undefined ? { fontFamily: fontFor(fontWeight) } : null),
  };
  return <RNText {...props} style={merged} />;
}

/** Pretendard를 붙인 TextInput (모양 없음. 모양이 필요하면 Field) */
export function TextInput({ style, ...props }: TextInputProps) {
  return <RNTextInput placeholderTextColor={color.subOnFill} {...props} style={[styles.inputText, style]} />;
}

const ICONS = {
  back: 'chevron-left',
  next: 'chevron-right',
  home: 'home',
  events: 'calendar',
  club: 'users',
  my: 'user',
  search: 'search',
  bell: 'bell',
  camera: 'camera',
  plus: 'plus',
  check: 'check',
  close: 'x',
  more: 'more-horizontal',
  alert: 'alert-circle',
  share: 'share',
  heart: 'heart',
  image: 'image',
} as const satisfies Record<string, ComponentProps<typeof Feather>['name']>;

export type IconName = keyof typeof ICONS;

/** 선 아이콘. 이름은 쓰임 이름 — 아이콘 세트를 바꾸면 ICONS만 고친다 */
export function Icon({ name, size: px = size.icon, color: tint = color.text }: { name: IconName; size?: number; color?: string }) {
  return <Feather name={ICONS[name]} size={px} color={tint} />;
}

/** 아이콘 글꼴 (루트에서 Pretendard와 같이 읽는다) */
export const iconFonts = Feather.font;

/** 화면 틀. footer는 화면 아래 고정 버튼 자리 (키보드가 올라오면 같이 올라감) */
export function Screen({ children, footer }: { children: ReactNode; footer?: ReactNode }) {
  return (
    <SafeAreaView style={styles.screen}>
      <KeyboardAvoidingView style={styles.fill} behavior={AVOID_KEYBOARD}>
        <View style={styles.body}>{children}</View>
        {footer ? <View style={styles.footer}>{footer}</View> : null}
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}

export function Title({ children }: { children: ReactNode }) {
  return <Text style={type.title}>{children}</Text>;
}

export function Sub({ children }: { children: ReactNode }) {
  return <Text style={styles.sub}>{children}</Text>;
}

export function ErrorText({ children }: { children?: ReactNode }) {
  return children ? <Text style={styles.error}>{children}</Text> : null;
}

const BUTTON = {
  primary: { box: { backgroundColor: color.primary }, text: color.onPrimary },
  secondary: { box: { backgroundColor: color.fill }, text: color.text },
  kakao: { box: { backgroundColor: color.kakao }, text: color.onKakao },
  danger: { box: { backgroundColor: color.danger }, text: color.onPrimary },
  plain: { box: { backgroundColor: 'transparent', height: 48 }, text: color.sub },
} as const;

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
  variant?: keyof typeof BUTTON;
}) {
  const off = disabled || busy;
  const look = BUTTON[variant];
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ disabled: off, busy }}
      onPress={off ? undefined : onPress}
      style={({ pressed }) => [styles.button, look.box, off && styles.off, pressed && !off && styles.pressed]}
    >
      {busy ? <ActivityIndicator color={look.text} /> : <Text style={[type.button, { color: look.text }]}>{label}</Text>}
    </Pressable>
  );
}

export function Field({ label, error, hint, onFocus, onBlur, multiline, ...input }: TextInputProps & { label: string; error?: string; hint?: string }) {
  const [focused, setFocused] = useState(false);
  return (
    <View style={styles.field}>
      <Text style={styles.label}>{label}</Text>
      <TextInput
        accessibilityLabel={label}
        multiline={multiline}
        onFocus={(e) => {
          setFocused(true);
          onFocus?.(e);
        }}
        onBlur={(e) => {
          setFocused(false);
          onBlur?.(e);
        }}
        style={[styles.input, multiline && styles.inputMulti, focused && styles.inputFocus, error ? styles.inputError : null]}
        {...input}
      />
      {error ? <Text style={styles.error}>{error}</Text> : hint ? <Text style={styles.hint}>{hint}</Text> : null}
    </View>
  );
}

export function Check({ label, checked, onToggle, left, right }: { label: string; checked: boolean; onToggle: () => void; left?: ReactNode; right?: ReactNode }) {
  return (
    <View style={styles.checkRow}>
      <Pressable accessibilityRole="checkbox" accessibilityState={{ checked }} onPress={onToggle} style={[styles.checkHit, left ? { paddingVertical: space.sm } : null]}>
        <View style={[styles.circle, checked && styles.circleOn]}>
          {checked ? <Icon name="check" size={size.iconXs} color={color.onPrimary} /> : null}
        </View>
        {left}
        <Text style={styles.checkLabel}>{label}</Text>
      </Pressable>
      {right}
    </View>
  );
}

export function Loading() {
  return (
    <View style={styles.center}>
      <ActivityIndicator color={color.sub} />
    </View>
  );
}

/** 뒤로 가기. 주소로 바로 들어와 뒤가 없으면 홈으로 */
export const goBack = () => goBackOr('/home');

/** 뒤로 가기. 뒤가 없으면 fallback으로 (공유 링크로 연 행사 상세 → 행사 탭) */
export function goBackOr(fallback: Href) {
  if (router.canGoBack()) {
    router.back();
  } else {
    router.replace(fallback);
  }
}

/** 위 줄: 뒤로 ‹ · 가운데 제목 · 오른쪽 자리 */
export function Header({ title, right, back = true, onBack = goBack }: { title: string; right?: ReactNode; back?: boolean; onBack?: () => void }) {
  return (
    <View style={styles.header}>
      <View style={styles.headerSide}>
        {back ? (
          <Pressable accessibilityRole="button" accessibilityLabel="뒤로" onPress={onBack} hitSlop={10} style={styles.headerBack}>
            <Icon name="back" />
          </Pressable>
        ) : null}
      </View>
      <Text style={styles.headerTitle} numberOfLines={1}>
        {title}
      </Text>
      <View style={[styles.headerSide, styles.headerRight]}>{right}</View>
    </View>
  );
}

/** 헤더 오른쪽 글 버튼 ('+ 등록' · '초기화') */
export function HeaderAction({ label, onPress }: { label: string; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" onPress={onPress} hitSlop={10} style={styles.headerAction}>
      <Text style={[type.label, { color: color.sub }]}>{label}</Text>
    </Pressable>
  );
}

/** 헤더 오른쪽 아이콘 버튼 */
export function IconButton({ icon, name, onPress }: { icon: IconName; name: string; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={name} onPress={onPress} hitSlop={6} style={styles.iconButton}>
      <Icon name={icon} />
    </Pressable>
  );
}

/** 바꾸기 (캘린더 | 목록 · 다가오는 | 지난) */
export function Segmented<T extends string>({ options, value, onChange }: { options: readonly { value: T; label: string }[]; value: T; onChange: (value: T) => void }) {
  return (
    <View accessibilityRole="tablist" style={styles.segmented}>
      {options.map((o) => {
        const on = o.value === value;
        return (
          <Pressable
            key={o.value}
            accessibilityRole="tab"
            accessibilityState={{ selected: on }}
            onPress={() => onChange(o.value)}
            style={[styles.segment, on && styles.segmentOn]}
          >
            <Text style={[type.labelStrong, { color: on ? color.text : color.subOnFill }]}>{o.label}</Text>
          </Pressable>
        );
      })}
    </View>
  );
}

/** 이름 · 값 한 줄 (일시 · 장소) */
export function InfoRow({ label, value, onPress, right }: { label: string; value: string; onPress?: () => void; right?: ReactNode }) {
  return (
    <Pressable
      accessibilityRole={onPress ? 'button' : undefined}
      disabled={!onPress}
      onPress={onPress}
      style={({ pressed }) => [styles.info, pressed && onPress && styles.pressed]}
    >
      <Text style={type.bodyStrong}>{label}</Text>
      <Text style={styles.infoValue}>{value}</Text>
      {right}
    </Pressable>
  );
}

/** 아래에서 올라오는 시트. 배경을 누르면 닫힘 */
export function Sheet({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  return (
    <Modal transparent visible animationType="fade" onRequestClose={onClose}>
      <KeyboardAvoidingView style={styles.sheetWrap} behavior={AVOID_KEYBOARD}>
        <Pressable accessibilityLabel="닫기" style={[StyleSheet.absoluteFill, { backgroundColor: color.scrim }]} onPress={onClose} />
        <View style={styles.sheet}>
          <Text style={type.section}>{title}</Text>
          {children}
        </View>
      </KeyboardAvoidingView>
    </Modal>
  );
}

/** 목록 한 줄 */
export function Row({ title, sub, left, right, onPress }: { title: string; sub?: string; left?: ReactNode; right?: ReactNode; onPress?: () => void }) {
  return (
    <Pressable
      accessibilityRole={onPress ? 'button' : undefined}
      onPress={onPress}
      style={({ pressed }) => [styles.row, pressed && onPress && styles.pressed]}
      disabled={!onPress}
    >
      {left}
      <View style={styles.rowText}>
        <Text style={type.rowTitle} numberOfLines={1}>
          {title}
        </Text>
        {sub ? (
          <Text style={styles.rowSub} numberOfLines={1}>
            {sub}
          </Text>
        ) : null}
      </View>
      {right ?? (onPress ? <Icon name="next" size={size.iconSm} color={color.faint} /> : null)}
    </Pressable>
  );
}

/** 동그란 프로필 사진. 없거나 못 불러오면 닉네임 첫 글자. 옆에 이름이 있으므로 화면 낭독은 건너뛴다 */
export function Avatar({ uri, name, size: d = size.avatar }: { uri?: string | null; name: string; size?: number }) {
  const [failed, setFailed] = useState<string>();
  const round = { width: d, height: d, borderRadius: radius.pill, backgroundColor: color.fillStrong };
  if (uri && uri !== failed) {
    return <Image source={{ uri }} onError={() => setFailed(uri)} accessible={false} style={round} />;
  }
  return (
    <View aria-hidden style={[round, { alignItems: 'center', justifyContent: 'center' }]}>
      <Text style={[d > size.avatar ? type.title : type.bodyStrong, { color: color.subOnFill }]}>{[...name][0] ?? ''}</Text>
    </View>
  );
}

/** 회색 면 카드 (홈 요약 · 묶음) */
export function Card({ children, onPress }: { children: ReactNode; onPress?: () => void }) {
  if (!onPress) {
    return <View style={styles.card}>{children}</View>;
  }
  return (
    <Pressable accessibilityRole="button" onPress={onPress} style={({ pressed }) => [styles.card, pressed && styles.pressed]}>
      {children}
    </Pressable>
  );
}

/** 카드 안 보조 글 (회색 면 위라 한 단계 진한 색) */
export function CardSub({ children }: { children: ReactNode }) {
  return <Text style={styles.cardSub}>{children}</Text>;
}

const BADGE = {
  default: { box: { backgroundColor: color.fillStrong }, text: color.text },
  strong: { box: { backgroundColor: color.primary }, text: color.onPrimary },
  danger: { box: { backgroundColor: color.dangerSoft }, text: color.danger },
} as const;

/** 상태 표시 알약 ('예약됨' · '승인 대기') */
export function Badge({ label, tone = 'default' }: { label: string; tone?: keyof typeof BADGE }) {
  return (
    <View style={[styles.badge, BADGE[tone].box]}>
      <Text style={[styles.badgeText, { color: BADGE[tone].text }]}>{label}</Text>
    </View>
  );
}

/** 묶음 제목 + 오른쪽 자리 */
export function Section({ title, right }: { title: string; right?: ReactNode }) {
  return (
    <View style={styles.section}>
      <Text style={type.section}>{title}</Text>
      {right}
    </View>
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
      <Text style={[type.labelStrong, { color: on ? color.onPrimary : color.subOnFill }]}>{label}</Text>
    </Pressable>
  );
}

/**
 * 비어 있음. title이 있으면 화면 하나를 채우는 큰 모양(제목 + 설명 + 버튼),
 * 없으면 목록 안 한 줄
 */
export function Empty({ children, title, action }: { children?: ReactNode; title?: string; action?: ReactNode }) {
  if (!title) {
    return <Text style={styles.emptyLine}>{children}</Text>;
  }
  return (
    <View style={styles.empty}>
      <Text style={type.title}>{title}</Text>
      {children ? <Text style={styles.sub}>{children}</Text> : null}
      {action ? <View style={styles.emptyAction}>{action}</View> : null}
    </View>
  );
}

/** 불러오기 실패 + 다시 시도 */
export function ErrorState({ message, onRetry }: { message?: string; onRetry?: () => void }) {
  return (
    <Empty title="불러오지 못했어요" action={onRetry ? <Button variant="secondary" label="다시 시도" onPress={onRetry} /> : undefined}>
      {message ?? '잠시 뒤 다시 시도해 주세요.'}
    </Empty>
  );
}

/** 입력 · 고르기 묶음 이름 (Field 이름과 같은 모양) */
export function Label({ children }: { children: ReactNode }) {
  return <Text style={styles.label}>{children}</Text>;
}

/** 얇은 구분선 */
export function Divider() {
  return <View style={styles.divider} />;
}

/** 검색칸: 회색 채움 + 돋보기 */
export function SearchField(props: TextInputProps) {
  return (
    <View style={styles.search}>
      <Icon name="search" size={size.iconSm} color={color.subOnFill} />
      <TextInput returnKeyType="search" {...props} style={styles.searchInput} />
    </View>
  );
}

/** ‹ · › 동그란 단계 버튼 (날짜 · 시 · 길이) */
export function StepButton({ dir, name, disabled, onPress }: { dir: 'prev' | 'next'; name: string; disabled?: boolean; onPress: () => void }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={name}
      accessibilityState={{ disabled }}
      disabled={disabled}
      onPress={onPress}
      style={[styles.step, disabled && styles.stepOff]}
    >
      <Icon name={dir === 'prev' ? 'back' : 'next'} size={size.iconSm} />
    </Pressable>
  );
}

/** 고른 줄 표시 (목록 오른쪽 ✓) */
export function Picked({ on }: { on: boolean }) {
  return on ? <Icon name="check" size={size.iconSm} /> : <View style={{ width: size.iconSm }} />;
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
  fill: { flex: 1 },
  screen: { flex: 1, backgroundColor: color.bg },
  body: { flex: 1, paddingHorizontal: space.page, paddingTop: space.sm, paddingBottom: space.lg, gap: space.lg, maxWidth: 480, width: '100%', alignSelf: 'center' },
  footer: { paddingHorizontal: space.page, paddingBottom: space.lg, gap: space.sm, maxWidth: 480, width: '100%', alignSelf: 'center' },
  center: { flex: 1, alignItems: 'center', justifyContent: 'center', backgroundColor: color.bg },
  sub: { ...type.body, color: color.sub },
  error: { ...type.caption, color: color.danger },
  hint: { ...type.caption, color: color.sub },
  label: { ...type.label, color: color.sub },
  off: { opacity: 0.4 },
  pressed: { opacity: 0.7 },

  button: { height: size.button, borderRadius: radius.lg, alignItems: 'center', justifyContent: 'center', paddingHorizontal: space.lg },

  inputText: { ...type.body, color: color.text },
  field: { gap: space.sm },
  input: { height: size.field, borderRadius: radius.lg, backgroundColor: color.fill, paddingHorizontal: 18, borderWidth: 1.5, borderColor: color.fill },
  // 더 길어지면 칸 안에서 스크롤한다 (끝없이 자라면 쓰는 줄이 키보드 뒤로 숨는다)
  inputMulti: { height: undefined, minHeight: 112, maxHeight: 240, paddingTop: space.lg, paddingBottom: space.lg, textAlignVertical: 'top' },
  inputFocus: { borderColor: color.accent },
  inputError: { borderColor: color.danger },

  checkRow: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', minHeight: 46, gap: space.md },
  checkHit: { flexDirection: 'row', alignItems: 'center', gap: 14, flexShrink: 1 },
  circle: {
    width: size.check,
    height: size.check,
    borderRadius: size.check / 2,
    borderWidth: 1.5,
    borderColor: color.faint,
    backgroundColor: color.bg,
    alignItems: 'center',
    justifyContent: 'center',
  },
  circleOn: { backgroundColor: color.primary, borderColor: color.primary },
  checkLabel: { ...type.body, flexShrink: 1 },

  header: { flexDirection: 'row', alignItems: 'center', minHeight: size.touch, marginHorizontal: -space.xs },
  headerSide: { minWidth: 64, flexDirection: 'row', alignItems: 'center' },
  headerRight: { justifyContent: 'flex-end' },
  headerBack: { width: size.touch, height: size.touch, justifyContent: 'center' },
  headerTitle: { ...type.headerTitle, flex: 1, textAlign: 'center' },

  headerAction: { minHeight: size.touch, justifyContent: 'center' },
  iconButton: { width: size.touch, height: size.touch, alignItems: 'center', justifyContent: 'center' },

  segmented: { flexDirection: 'row', height: 44, borderRadius: radius.md, backgroundColor: color.fill, padding: 4 },
  segment: { flex: 1, borderRadius: radius.sm, alignItems: 'center', justifyContent: 'center' },
  segmentOn: { backgroundColor: color.bg },

  info: { flexDirection: 'row', gap: space.lg, paddingVertical: space.lg, borderBottomWidth: 1, borderBottomColor: color.line },
  infoValue: { ...type.body, color: color.sub, flex: 1, textAlign: 'right' },

  sheetWrap: { flex: 1, justifyContent: 'flex-end' },
  sheet: {
    backgroundColor: color.bg,
    padding: space.page,
    paddingBottom: space.xxl,
    gap: space.md,
    borderTopLeftRadius: radius.xl,
    borderTopRightRadius: radius.xl,
    maxWidth: 480,
    maxHeight: '90%',
    width: '100%',
    alignSelf: 'center',
  },

  row: { flexDirection: 'row', alignItems: 'center', gap: space.md, paddingVertical: 13, borderBottomWidth: 1, borderBottomColor: color.line },
  rowText: { flex: 1, gap: 2 },
  rowSub: { ...type.label, color: color.sub },

  card: { backgroundColor: color.surface, borderRadius: radius.xl, padding: space.xl, gap: space.xs },
  cardSub: { ...type.label, color: color.subOnFill },

  badge: { height: size.badge, borderRadius: radius.pill, paddingHorizontal: 10, justifyContent: 'center' },
  badgeText: { ...type.caption, fontFamily: type.labelStrong.fontFamily },

  section: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', paddingTop: space.sm },

  chip: { height: size.chip, paddingHorizontal: space.lg, borderRadius: radius.pill, backgroundColor: color.fill, justifyContent: 'center' },
  chipOn: { backgroundColor: color.primary },

  divider: { height: 1, backgroundColor: color.line },
  search: { flexDirection: 'row', alignItems: 'center', gap: space.sm, height: 48, borderRadius: radius.lg, backgroundColor: color.fill, paddingHorizontal: space.lg },
  searchInput: { flex: 1, height: '100%' },
  step: { width: size.touch, height: size.touch, borderRadius: radius.pill, backgroundColor: color.fill, alignItems: 'center', justifyContent: 'center' },
  stepOff: { opacity: 0.3 },
  emptyLine: { ...type.body, color: color.sub, textAlign: 'center', paddingVertical: space.xxl },
  empty: { paddingTop: 120, gap: space.sm },
  emptyAction: { paddingTop: space.lg },
});

/** 서버 시각(UTC)을 기기 시간대의 '12.11' · '12.11 20:41'로 */
export function shortDate(iso: string, time = false): string {
  const d = new Date(iso);
  const date = `${d.getMonth() + 1}.${d.getDate()}`;
  if (!time) return date;
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}
