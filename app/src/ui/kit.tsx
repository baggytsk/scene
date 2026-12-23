import Feather from '@expo/vector-icons/Feather';
import { router, type Href } from 'expo-router';
import { useEffect, useState, type ComponentProps, type ReactNode } from 'react';
import {
  ActivityIndicator,
  Alert,
  BackHandler,
  Image,
  Keyboard,
  KeyboardAvoidingView,
  Modal,
  Platform,
  Pressable,
  ScrollView,
  Switch,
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
  plain: { box: { backgroundColor: 'transparent', height: 44 }, text: color.sub },
} as const;

export function Button({
  label,
  onPress,
  disabled,
  busy,
  variant = 'primary',
  small,
}: {
  label: string;
  onPress: () => void;
  disabled?: boolean;
  busy?: boolean;
  variant?: keyof typeof BUTTON;
  /** 줄 안의 낮은 버튼 (승인 · 거절) */
  small?: boolean;
}) {
  const off = disabled || busy;
  const look = BUTTON[variant];
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ disabled: off, busy }}
      hitSlop={small ? 4 : undefined}
      onPress={off ? undefined : onPress}
      style={({ pressed }) => [styles.button, look.box, small && styles.buttonSm, off && styles.off, pressed && !off && styles.pressed]}
    >
      {busy ? <ActivityIndicator color={look.text} /> : <Text style={[small || variant === 'plain' ? type.labelStrong : type.button, { color: look.text }]}>{label}</Text>}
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

/** onLabel: 글을 누르면 하는 일이 따로 있을 때 (약관 전문 보기). 그때는 동그라미만 체크한다 */
export function Check({ label, checked, onToggle, onLabel, left, right }: { label: string; checked: boolean; onToggle: () => void; onLabel?: () => void; left?: ReactNode; right?: ReactNode }) {
  if (onLabel) {
    return (
      <View style={styles.checkRow}>
        <View style={styles.checkHit}>
          <Pressable accessibilityRole="checkbox" accessibilityLabel={label} accessibilityState={{ checked }} onPress={onToggle} hitSlop={10}>
            <View style={[styles.circle, checked && styles.circleOn]}>{checked ? <Icon name="check" size={size.iconXs} color={color.onPrimary} /> : null}</View>
          </Pressable>
          <Pressable accessibilityRole="link" accessibilityLabel={`${label} 전문 보기`} onPress={onLabel} style={styles.checkLink}>
            <Text style={styles.checkLabel}>{label}</Text>
          </Pressable>
        </View>
        {right}
      </View>
    );
  }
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
export function HeaderAction({ label, onPress, disabled, busy }: { label: string; onPress: () => void; disabled?: boolean; busy?: boolean }) {
  const off = disabled || busy;
  return (
    <Pressable accessibilityRole="button" accessibilityState={{ disabled: off, busy }} disabled={off} onPress={onPress} hitSlop={10} style={[styles.headerAction, disabled && styles.off]}>
      {busy ? <ActivityIndicator color={color.sub} /> : <Text style={styles.headerNote}>{label}</Text>}
    </Pressable>
  );
}

/** 헤더 오른쪽 글 ('1 / 3') */
export function HeaderNote({ children }: { children: ReactNode }) {
  return <Text style={[styles.headerNote, styles.headerNotePad]}>{children}</Text>;
}

/** 탭 화면 위 줄: 왼쪽 이름 + 오른쪽 자리. brand는 'SCENE.' */
export function TopBar({ title, brand, onTitle, right }: { title: string; brand?: boolean; onTitle?: () => void; right?: ReactNode }) {
  return (
    <View style={styles.topBar}>
      <Pressable accessibilityRole={onTitle ? 'button' : undefined} disabled={!onTitle} onPress={onTitle} style={styles.topTitle}>
        <Text style={brand ? type.brand : type.pageTitle} numberOfLines={1}>
          {title}
        </Text>
      </Pressable>
      {right}
    </View>
  );
}

/** 목록 위에 떠 있는 알약 버튼 (글쓰기 · 동아리 만들기). 목록 끝에 FAB_SPACE만큼 비워 둔다 */
export function FloatingButton({ label, onPress }: { label: string; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" onPress={onPress} style={({ pressed }) => [styles.fab, pressed && styles.pressed]}>
      <Icon name="plus" size={size.iconSm} color={color.onPrimary} />
      <Text style={[type.bodyStrong, { color: color.onPrimary }]}>{label}</Text>
    </Pressable>
  );
}

export const FAB_SPACE = size.fab + space.xxl;

/** 헤더 오른쪽 아이콘 버튼 */
export function IconButton({ icon, name, quiet, onPress }: { icon: IconName; name: string; /** 작고 옅게 (달 · 주 넘기기) */ quiet?: boolean; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={name} onPress={onPress} hitSlop={6} style={[styles.iconButton, quiet && { width: 32 }]}>
      <Icon name={icon} size={quiet ? size.iconSm : size.icon} color={quiet ? color.faint : color.text} />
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

/**
 * 메뉴 한 줄: 이름 + 값 · 배지. 누를 수 있으면 끝에 ›.
 * right를 주면 › 대신 그것을 보인다 (null이면 아무것도)
 */
export function InfoRow({ label, value, badge, danger, onPress, right }: { label: string; value?: string; badge?: string; danger?: boolean; onPress?: () => void; right?: ReactNode }) {
  return (
    <Pressable
      accessibilityRole={onPress ? 'button' : undefined}
      disabled={!onPress}
      onPress={onPress}
      style={({ pressed }) => [styles.info, pressed && onPress && styles.pressed]}
    >
      <Text style={[type.menu, danger && { color: color.danger }]}>{label}</Text>
      <Text style={styles.infoValue}>{value ?? ''}</Text>
      {badge ? <Badge label={badge} /> : right !== undefined ? right : onPress ? <Icon name="next" size={size.iconSm} color={color.chevron} /> : null}
    </Pressable>
  );
}

/** 켜고 끄는 한 줄 */
export function SwitchRow({ label, sub, value, onChange }: { label: string; sub?: string; value: boolean; onChange: (on: boolean) => void }) {
  return (
    <View style={styles.switchRow}>
      <View style={{ flex: 1, gap: 2 }}>
        <Text style={type.menu}>{label}</Text>
        {sub ? <Text style={styles.rowSub}>{sub}</Text> : null}
      </View>
      <Switch
        accessibilityLabel={label}
        value={value}
        onValueChange={onChange}
        trackColor={{ true: color.primary, false: color.fillStrong }}
        thumbColor={color.bg}
        ios_backgroundColor={color.fillStrong}
        {...(Platform.OS === 'web' ? { activeThumbColor: color.bg } : null)}
      />
    </View>
  );
}

/** 누르면 시트에서 고르는 한 줄. 하나만 고르면 바로 닫히고, multiple은 '확인'으로 닫는다 */
export function PickRow<T extends string | number>({ label, placeholder = '고르기', options, selected, multiple, error, onPick }: {
  label: string;
  placeholder?: string;
  options: readonly { value: T; label: string }[];
  selected: readonly T[];
  multiple?: boolean;
  error?: string;
  onPick: (value: T) => void;
}) {
  const [open, setOpen] = useState(false);
  const value = options.filter((o) => selected.includes(o.value)).map((o) => o.label).join(', ');
  return (
    <View>
      <InfoRow label={label} value={value || placeholder} onPress={() => setOpen(true)} />
      <ErrorText>{error}</ErrorText>
      {open ? (
        <Sheet title={label} onClose={() => setOpen(false)}>
          <ScrollView style={{ flexGrow: 0, flexShrink: 1 }}>
            {options.map((o) => {
              const on = selected.includes(o.value);
              return (
                <Pressable
                  key={o.value}
                  accessibilityRole={multiple ? 'checkbox' : 'radio'}
                  accessibilityState={{ checked: on }}
                  onPress={() => {
                    onPick(o.value);
                    if (!multiple) setOpen(false);
                  }}
                  style={styles.info}
                >
                  <Text style={[on ? type.bodyStrong : type.menu, { flex: 1 }]}>{o.label}</Text>
                  <Picked on={on} />
                </Pressable>
              );
            })}
          </ScrollView>
          {multiple ? <Button label="확인" onPress={() => setOpen(false)} /> : null}
        </Sheet>
      ) : null}
    </View>
  );
}

/** 누르면 시트가 열리고 그 안에서 값을 고치는 한 줄 (시간 · 기간) */
export function SheetRow({ label, value, error, children }: { label: string; value: string; error?: string; children: ReactNode }) {
  const [open, setOpen] = useState(false);
  return (
    <View>
      <InfoRow label={label} value={value} onPress={() => setOpen(true)} />
      <ErrorText>{error}</ErrorText>
      {open ? (
        <Sheet title={label} onClose={() => setOpen(false)}>
          <ScrollView style={{ flexGrow: 0, flexShrink: 1 }} contentContainerStyle={{ gap: space.lg }}>
            {children}
          </ScrollView>
          <Button label="확인" onPress={() => setOpen(false)} />
        </Sheet>
      ) : null}
    </View>
  );
}

let openSheets = 0;

/** 시트를 닫고 다른 창(앨범)을 열 때. iOS는 닫히는 중에 새 창을 띄우지 못한다 */
export function afterSheet(run: () => void) {
  setTimeout(run, Platform.OS === 'ios' ? 500 : 0);
}

/** 아래에서 올라오는 시트. 배경을 누르면 닫힘 */
export function Sheet({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  useEffect(() => {
    openSheets += 1;
    return () => {
      openSheets -= 1;
    };
  }, []);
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
export function Row({ title, sub, left, right, lines = 1, onPress }: { title: string; sub?: string; /** 제목 최대 줄 수 */ lines?: number; left?: ReactNode; right?: ReactNode; onPress?: () => void }) {
  return (
    <Pressable
      accessibilityRole={onPress ? 'button' : undefined}
      onPress={onPress}
      style={({ pressed }) => [styles.row, pressed && onPress && styles.pressed]}
      disabled={!onPress}
    >
      {left}
      <View style={styles.rowText}>
        <Text style={type.rowTitle} numberOfLines={lines}>
          {title}
        </Text>
        {sub ? (
          <Text style={styles.rowSub} numberOfLines={1}>
            {sub}
          </Text>
        ) : null}
      </View>
      <View style={left ? undefined : styles.rowRight}>{right !== undefined ? right : onPress ? <Icon name="next" size={size.iconSm} color={color.chevron} /> : null}</View>
    </Pressable>
  );
}

/** 줄 오른쪽 글 ('모집 중' · '수정') */
export function RowNote({ children }: { children: ReactNode }) {
  return <Text style={styles.rowNote}>{children}</Text>;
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
export function Chip({ label, name, on, onPress, disabled }: { label: string; /** 화면 낭독 이름 */ name?: string; on?: boolean; onPress?: () => void; disabled?: boolean }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={name ?? label}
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
    <Empty title="불러오지 못했어요" action={onRetry ? <Button label="다시 시도하기" onPress={onRetry} /> : undefined}>
      {message ?? '연결을 확인하고 다시 시도해 주세요.'}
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
      <Icon name="search" size={size.iconSm} />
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

type Question = { title: string; message: string; ok: string; tone: 'danger' | 'primary'; answer: (ok: boolean) => void };
let ask: ((q: Question) => void) | undefined;

/** 확인 창 (ST-04). 시트가 떠 있으면 그 위에 그릴 수 없어 시스템 창으로 묻는다 */
export function confirm(title: string, message: string, ok = '확인', tone: Question['tone'] = 'danger'): Promise<boolean> {
  return new Promise((resolve) => {
    if (ask && openSheets === 0) {
      ask({ title, message, ok, tone, answer: resolve });
    } else if (Platform.OS === 'web') {
      resolve(window.confirm(`${title}\n\n${message}`));
    } else {
      Alert.alert(title, message, [
        { text: '취소', style: 'cancel', onPress: () => resolve(false) },
        { text: ok, style: tone === 'danger' ? 'destructive' : 'default', onPress: () => resolve(true) },
      ]);
    }
  });
}

/** 확인 창이 그려지는 자리. 루트에 하나만 둔다 */
export function ConfirmHost() {
  const [question, setQuestion] = useState<Question | null>(null);
  useEffect(() => {
    ask = (q) => {
      Keyboard.dismiss();
      // 묻는 중에 또 물으면 앞의 것은 취소로 끝낸다
      setQuestion((now) => {
        now?.answer(false);
        return q;
      });
    };
    return () => {
      ask = undefined;
    };
  }, []);
  useEffect(() => {
    if (!question || Platform.OS === 'web') return;
    const back = BackHandler.addEventListener('hardwareBackPress', () => {
      question.answer(false);
      setQuestion(null);
      return true;
    });
    return () => back.remove();
  }, [question]);
  if (!question) return null;
  const close = (ok: boolean) => {
    setQuestion(null);
    question.answer(ok);
  };
  return (
    <View accessibilityViewIsModal style={[StyleSheet.absoluteFill, styles.dialogWrap]}>
      <Pressable accessibilityLabel="닫기" style={[StyleSheet.absoluteFill, { backgroundColor: color.scrim }]} onPress={() => close(false)} />
      <View accessibilityRole="alert" style={styles.dialog}>
        <Text style={type.section}>{question.title}</Text>
        <Text style={[type.label, { color: color.sub }]}>{question.message}</Text>
        <View style={styles.dialogButtons}>
          <View style={styles.fill}>
            <Button variant="secondary" label="취소" onPress={() => close(false)} />
          </View>
          <View style={styles.fill}>
            <Button variant={question.tone} label={question.ok} onPress={() => close(true)} />
          </View>
        </View>
      </View>
    </View>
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
  body: { flex: 1, paddingHorizontal: space.page, paddingBottom: space.lg, gap: space.lg, maxWidth: 480, width: '100%', alignSelf: 'center' },
  footer: { paddingHorizontal: space.page, paddingBottom: space.lg, gap: space.sm, maxWidth: 480, width: '100%', alignSelf: 'center' },
  center: { flex: 1, alignItems: 'center', justifyContent: 'center', backgroundColor: color.bg },
  sub: { ...type.body, color: color.sub },
  error: { ...type.caption, color: color.danger },
  hint: { ...type.caption, color: color.sub },
  label: { ...type.captionStrong, color: color.sub },
  off: { opacity: 0.4 },
  pressed: { opacity: 0.7 },

  button: { height: size.button, borderRadius: radius.lg, alignItems: 'center', justifyContent: 'center', paddingHorizontal: space.lg },

  buttonSm: { height: size.buttonSm, borderRadius: radius.md },

  // 한 줄 입력에 lineHeight를 주면 iOS에서 글이 위로 붙는다
  inputText: { fontFamily: type.input.fontFamily, fontSize: type.input.fontSize, letterSpacing: type.input.letterSpacing, color: color.text },
  field: { gap: space.sm },
  input: { height: size.field, borderRadius: radius.field, backgroundColor: color.fill, paddingHorizontal: 18, borderWidth: 1.5, borderColor: color.fill },
  // 더 길어지면 칸 안에서 스크롤한다 (끝없이 자라면 쓰는 줄이 키보드 뒤로 숨는다)
  inputMulti: { height: undefined, minHeight: 112, maxHeight: 240, paddingTop: space.lg, paddingBottom: space.lg, textAlignVertical: 'top', lineHeight: 24 },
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
  checkLabel: { ...type.menu, flexShrink: 1 },
  checkLink: { flexShrink: 1, minHeight: size.touch, justifyContent: 'center' },

  header: { flexDirection: 'row', alignItems: 'center', minHeight: size.touch, marginHorizontal: -space.xs, marginBottom: space.lg },
  headerSide: { minWidth: 64, flexDirection: 'row', alignItems: 'center' },
  headerRight: { justifyContent: 'flex-end' },
  headerBack: { width: size.touch, height: size.touch, justifyContent: 'center' },
  headerTitle: { ...type.headerTitle, flex: 1, textAlign: 'center' },

  headerAction: { minHeight: size.touch, justifyContent: 'center', paddingRight: space.xs },
  headerNote: { ...type.captionStrong, color: color.sub },
  headerNotePad: { paddingRight: space.xs },
  topBar: { flexDirection: 'row', alignItems: 'center', gap: space.xs, minHeight: size.touch, marginBottom: space.lg },
  topTitle: { flex: 1, minHeight: size.touch, justifyContent: 'center' },
  fab: { position: 'absolute', right: space.page, bottom: space.xl, flexDirection: 'row', alignItems: 'center', gap: space.sm, height: size.fab, paddingLeft: 18, paddingRight: 22, borderRadius: radius.pill, backgroundColor: color.primary },
  iconButton: { width: size.touch, height: size.touch, alignItems: 'center', justifyContent: 'center' },

  segmented: { flexDirection: 'row', height: 44, borderRadius: radius.pill, backgroundColor: color.fill, padding: 4 },
  segment: { flex: 1, borderRadius: radius.pill, alignItems: 'center', justifyContent: 'center' },
  segmentOn: { backgroundColor: color.bg },

  info: { flexDirection: 'row', alignItems: 'center', gap: space.sm, minHeight: 54, paddingVertical: 14, borderBottomWidth: 1, borderBottomColor: color.line },
  infoValue: { ...type.label, lineHeight: 20, color: color.sub, flex: 1, textAlign: 'right' },
  switchRow: { flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 64, paddingVertical: space.md },

  dialogWrap: { alignItems: 'center', justifyContent: 'center', padding: space.page },
  dialog: { width: '100%', maxWidth: 400, borderRadius: radius.xl, backgroundColor: color.bg, padding: space.page, gap: space.sm },
  dialogButtons: { flexDirection: 'row', gap: space.md, paddingTop: space.lg },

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

  row: { flexDirection: 'row', alignItems: 'center', gap: space.md, paddingTop: 13, paddingBottom: space.md, borderBottomWidth: 1, borderBottomColor: color.line },
  rowText: { flex: 1, gap: 2 },
  rowSub: { ...type.rowSub, color: color.sub },
  rowRight: { alignSelf: 'flex-start', minHeight: 22, justifyContent: 'center' },
  rowNote: { ...type.captionStrong, color: color.sub },

  card: { backgroundColor: color.surface, borderRadius: radius.xl, padding: space.xl, gap: space.xs },
  cardSub: { ...type.rowSub, color: color.subOnFill },

  badge: { height: size.badge, borderRadius: radius.pill, paddingHorizontal: 10, justifyContent: 'center' },
  badgeText: { ...type.captionStrong, fontSize: 12 },

  section: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', paddingTop: space.lg, paddingBottom: space.sm },

  chip: { height: size.chip, paddingHorizontal: space.lg, borderRadius: radius.pill, backgroundColor: color.fill, justifyContent: 'center' },
  chipOn: { backgroundColor: color.primary },

  divider: { height: 1, backgroundColor: color.line },
  search: { flexDirection: 'row', alignItems: 'center', gap: space.sm, height: 48, borderRadius: radius.field, backgroundColor: color.fill, paddingHorizontal: 14 },
  searchInput: { flex: 1, height: '100%', fontSize: type.label.fontSize },
  step: { width: size.touch, height: size.touch, borderRadius: radius.pill, backgroundColor: color.fill, alignItems: 'center', justifyContent: 'center' },
  stepOff: { opacity: 0.3 },
  emptyLine: { ...type.body, color: color.sub, textAlign: 'center', paddingVertical: space.xxl },
  empty: { paddingTop: 120, gap: space.sm },
  emptyAction: { paddingTop: space.lg },
});
