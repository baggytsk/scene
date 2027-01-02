import AntDesign from '@expo/vector-icons/AntDesign';
import Feather from '@expo/vector-icons/Feather';
import Ionicons from '@expo/vector-icons/Ionicons';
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
  Text as RNText,
  TextInput as RNTextInput,
  StyleSheet,
  View,
  useWindowDimensions,
  type TextInputProps,
  type TextProps,
  type TextStyle,
} from 'react-native';
import { SafeAreaView, useSafeAreaInsets } from 'react-native-safe-area-context';
import { color, fontFor, radius, size, space, type } from './tokens';
import { useTabTitle } from './title';
import { useWide } from './wide';

/**
 * 공통 부품. 색 · 크기는 tokens.ts에만 있고, 모양(그레이스케일 화면 12/24)은 여기서만 바꾼다.
 * 화면은 react-native의 Text · TextInput 대신 여기 Text · TextInput을 쓴다 (Pretendard를 붙이려고).
 */

const WEB = Platform.OS === 'web';

/** 웹은 브라우저가 한다. Android는 화면이 끝까지 그려져(edge-to-edge) adjustResize가 자리를 줄여 주지 않는다 */
const AVOID_KEYBOARD = Platform.OS === 'web' ? undefined : 'padding';

/** 배지와 전환 버튼은 한 줄이고, 글자를 크게 쓰면 두 줄까지 쓴다 */
const useShortLines = () => (useWindowDimensions().fontScale > 1.3 ? 2 : 1);

/** 한글을 낱말 단위로 줄바꿈 (iOS는 lineBreakStrategyIOS) */
const KEEP_WORDS = Platform.OS === 'web' ? ({ wordBreak: 'keep-all' } as TextStyle) : null;

/** Pretendard를 붙인 Text. 스타일의 fontWeight는 굵기에 맞는 글꼴 이름으로 바꾼다 */
export function Text({ style, ...props }: TextProps) {
  const { fontWeight, ...own }: TextStyle = StyleSheet.flatten(style) ?? {};
  const merged: TextStyle = {
    ...type.body,
    color: color.text,
    ...KEEP_WORDS,
    ...own,
    ...(own.fontSize !== undefined && own.lineHeight === undefined ? { lineHeight: Math.round(own.fontSize * 1.4) } : null),
    ...(fontWeight !== undefined ? { fontFamily: fontFor(fontWeight) } : null),
  };
  return <RNText lineBreakStrategyIOS="hangul-word" {...props} style={merged} />;
}

/** Pretendard를 붙인 TextInput (모양 없음. 모양이 필요하면 Field) */
export function TextInput({ style, ...props }: TextInputProps) {
  return <RNTextInput placeholderTextColor={color.sub} {...props} style={[styles.inputText, style]} />;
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
  minus: 'minus',
  check: 'check',
  close: 'x',
  more: 'more-horizontal',
  alert: 'alert-circle',
  share: 'share',
  heart: 'heart',
  image: 'image',
  clock: 'clock',
  place: 'map-pin',
  filter: 'sliders',
  up: 'chevron-up',
  down: 'chevron-down',
  comment: 'message-circle',
  send: 'send',
  lock: 'lock',
  download: 'download',
  copy: 'copy',
  external: 'arrow-up-right',
  explore: 'compass',
  scrap: 'bookmark',
  list: 'list',
  item: 'package',
  post: 'file-text',
  report: 'flag',
  shield: 'shield',
  trash: 'trash-2',
  block: 'slash',
  chart: 'bar-chart-2',
  logout: 'log-out',
  joined: 'user-check',
  joining: 'user-plus',
  mail: 'mail',
  review: 'clipboard',
  upload: 'upload',
  instagram: 'instagram',
  edit: 'edit-2',
  settings: 'sliders',
  gear: 'settings',
} as const satisfies Record<string, ComponentProps<typeof Feather>['name']>;

/** Feather에 없는 것 */
const MORE_ICONS = { ticket: 'ticket-outline', megaphone: 'megaphone-outline', heartOn: 'heart', scrapOn: 'bookmark', schedule: 'calendar-number-outline' } as const satisfies Record<string, ComponentProps<typeof Ionicons>['name']>;

/** 아이콘 글꼴에 선으로 된 모양이 없어 그림으로 둔 것. 20포인트 기준이라 더 크게 쓰지 않는다 */
const DRAWN = { clubTab: require('../../assets/icons/club-tab.png'), door: require('../../assets/icons/door.png') } as const;

export type IconName = keyof typeof ICONS | keyof typeof MORE_ICONS | keyof typeof DRAWN | 'landmark' | 'pin';

/** 선 아이콘. 이름은 쓰임 이름 — 아이콘 세트를 바꾸면 ICONS만 고친다 */
export function Icon({ name, size: px = size.icon, color: tint = color.text }: { name: IconName; size?: number; color?: string }) {
  if (name === 'landmark' || name === 'pin') return <AntDesign name={name === 'pin' ? 'pushpin' : 'bank'} size={px} color={tint} />;
  if (name === 'clubTab' || name === 'door') return <Image source={DRAWN[name]} accessible={false} tintColor={tint} style={{ width: px, height: px }} />;
  return name in MORE_ICONS ? <Ionicons name={MORE_ICONS[name as keyof typeof MORE_ICONS]} size={px} color={tint} /> : <Feather name={ICONS[name as keyof typeof ICONS]} size={px} color={tint} />;
}

/** 아이콘 글꼴 (루트에서 Pretendard와 같이 읽는다) */
export const iconFonts = { ...AntDesign.font, ...Feather.font, ...Ionicons.font };

/** 아래 고정 버튼과 화면 끝 사이 (홈 막대가 있으면 그만큼 뺀다) */
const FOOTER_GAP = 28;

/** 화면 틀. footer는 화면 아래 고정 버튼 자리 (키보드가 올라오면 같이 올라감) */
export function Screen({ children, footer, bar, bare, tab, explore, wide, full, narrow }: { /** 표가 있는 웹의 넓은 화면 */ wide?: boolean; /** 웹 본문 전체 너비 (1180). WideProvider 안이면 따로 적지 않아도 된다 */ full?: boolean; /** 넓은 자리 안에서도 폼과 상세는 720까지만 */ narrow?: boolean; /** 탐색 쪽 화면: 좌우 여백이 조금 좁다 */ explore?: boolean; children: ReactNode; footer?: ReactNode; /** 아래 버튼 자리 위에 선 */ bar?: boolean; /** 위 끝까지 그리는 화면 (내 동아리 대표 사진). 위 여백은 화면이 정한다 */ bare?: boolean; /** 탭 화면: 목록이 탭 바에 붙는다 (안전 영역은 탭 바가 맡음) */ tab?: boolean }) {
  const side = explore && { paddingHorizontal: space.explore };
  const bottom = Math.max(FOOTER_GAP - useSafeAreaInsets().bottom, space.sm);
  // 넓은 본문은 웹에서만. 앱은 화면 너비가 곧 본문이라 그대로 둔다
  const inWide = useWide();
  const broad = Platform.OS === 'web' && (full || inWide) && !narrow;
  const width = broad ? { maxWidth: 1180 } : wide || (narrow && Platform.OS === 'web') ? { maxWidth: 720 } : null;
  return (
    <SafeAreaView style={styles.screen} edges={[...(bare ? [] : (['top'] as const)), 'left', 'right', ...(tab ? [] : (['bottom'] as const))]}>
      <KeyboardAvoidingView style={styles.fill} behavior={AVOID_KEYBOARD}>
        <View style={[styles.body, side, width, (footer ? bar : tab) && { paddingBottom: 0 }]}>{children}</View>
        {footer ? <View style={[styles.footer, side, width, bar && styles.footerBar, { paddingBottom: bottom }]}>{footer}</View> : null}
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

/** 작은 안내 글 (목록 아래 · 버튼 위) */
export function Note({ children }: { children: ReactNode }) {
  return <Text style={[type.note, { color: color.sub }]}>{children}</Text>;
}

export function ErrorText({ children }: { children?: ReactNode }) {
  return children ? <Text style={styles.error}>{children}</Text> : null;
}

const BUTTON = {
  primary: { box: { backgroundColor: color.primary }, text: color.onPrimary },
  secondary: { box: WEB ? { backgroundColor: color.bg, borderWidth: 1, borderColor: color.control } : { backgroundColor: color.fill }, text: color.text },
  /** 카카오 규정: 모서리 12, 말풍선은 검은색, 문구는 '카카오 로그인' */
  kakao: { box: { backgroundColor: color.kakao, borderRadius: radius.md, minHeight: size.buttonLogin, borderWidth: 1, borderColor: color.kakao }, text: color.onKakao },
  /** 구글 규정: 흰 바탕 · 회색 테두리 1 · 정해진 글자색, G 로고는 색과 비율을 바꾸지 않는다 */
  google: { box: { backgroundColor: color.bg, borderRadius: radius.md, minHeight: size.buttonLogin, borderWidth: 1, borderColor: color.googleLine }, text: color.onGoogle },
  /** 애플 규정: 검은색이나 흰색만, 로고와 글자는 같은 색. 밝은 바탕에서는 검은 버튼 */
  apple: { box: { backgroundColor: color.apple, borderRadius: radius.md, minHeight: size.buttonLogin, borderWidth: 1, borderColor: color.apple }, text: color.onPrimary },
  appleStage: { box: { backgroundColor: color.bg, borderRadius: radius.md, minHeight: size.buttonLogin, borderWidth: 1, borderColor: color.googleLine }, text: color.apple },
  danger: { box: { backgroundColor: color.danger }, text: color.onPrimary },
  plain: { box: { backgroundColor: 'transparent', minHeight: 44 }, text: color.sub },
  /** 검은 바탕 위의 글 버튼 */
  stage: { box: { backgroundColor: 'transparent', minHeight: 44 }, text: color.onStageSub },
} as const;

export function Button({
  label,
  onPress,
  disabled,
  busy,
  variant = 'primary',
  small,
  bar,
  icon,
  logo,
}: {
  label: string;
  /** 로그인 버튼의 로고 (애플은 iOS 앱에만 있어 받아서 그린다) */
  logo?: ReactNode;
  /** 글 앞의 인스타그램 아이콘 */
  icon?: 'instagram';
  onPress: () => void;
  disabled?: boolean;
  busy?: boolean;
  variant?: keyof typeof BUTTON;
  /** 낮은 버튼 (확인 창 · 줄 안) */
  small?: boolean;
  /** 아래 바의 버튼 */
  bar?: boolean;
}) {
  const off = disabled || busy;
  /** 로그인 버튼: 로고는 왼쪽에 줄 맞추고 글자는 가운데 */
  const login = variant === 'kakao' || variant === 'google' || variant === 'apple' || variant === 'appleStage';
  // 조건이 안 찬 버튼은 흐리게 하지 않고 회색 면으로 (글이 읽혀야 무엇이 모자란지 안다). 글자도 옅게 해 회색 버튼과 가른다
  const look = disabled && variant !== 'plain' && !login ? { box: { backgroundColor: color.fill }, text: color.sub } : BUTTON[variant];
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityState={{ disabled: off, busy }}
      hitSlop={small ? 4 : undefined}
      onPress={off ? undefined : onPress}
      style={({ pressed }) => [styles.button, look.box, small && styles.buttonSm, bar && styles.buttonBar, disabled && (variant === 'plain' || login) && styles.off, pressed && !off && styles.pressed]}
    >
      {icon && !busy ? <Icon name={icon} size={18} color={variant === 'primary' ? color.onPrimaryInstagram : color.instagram} /> : null}
      {login && !busy ? (
        <View style={styles.loginLogo} pointerEvents="none">
          {variant === 'kakao' ? <Image source={require('../../assets/icons/kakao.png')} accessible={false} style={styles.loginMark} /> : null}
          {variant === 'google' ? <Image source={require('../../assets/icons/google.png')} accessible={false} style={styles.loginMark} /> : null}
          {logo}
        </View>
      ) : null}
      {busy ? <ActivityIndicator color={look.text} /> : <Text style={[variant === 'plain' || variant === 'stage' ? type.labelStrong : small ? type.bodyStrong : login ? type.login : type.button, { color: look.text, textAlign: 'center', flexShrink: 1 }, login && styles.loginLabel]}>{label}</Text>}
    </Pressable>
  );
}

export function Field({ label, error, hint, onFocus, onBlur, multiline, ...input }: TextInputProps & { label: string; error?: string; hint?: string }) {
  const [focused, setFocused] = useState(false);
  return (
    <View style={styles.field}>
      <Text style={styles.label}>{label}</Text>
      <View>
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
        {multiline && input.value ? <Text style={styles.count}>{`${[...input.value].length}자`}</Text> : null}
      </View>
      {error ? <Text style={styles.error}>{error}</Text> : hint ? <Text style={styles.hint}>{hint}</Text> : null}
    </View>
  );
}

const CHECK_GAP = 14;

/** 동그라미 고르기 한 줄. right는 따로 누르는 것 (약관 '보기') */
export function Check({ label, sub, checked, onToggle, left, right, children }: { label: string; sub?: string; /** 이름 아래 긴 설명. 동그라미 오른쪽 열 안에서만 줄이 바뀐다 */ children?: ReactNode; checked: boolean; onToggle: () => void; left?: ReactNode; right?: ReactNode }) {
  const row = (
    <View style={styles.checkRow}>
      <Pressable accessibilityRole="checkbox" accessibilityState={{ checked }} onPress={onToggle} style={[styles.checkHit, left ? { paddingVertical: space.sm } : null]}>
        <View style={[styles.circle, checked && styles.circleOn]}>
          {checked ? <Icon name="check" size={size.iconXs} color={color.onPrimary} /> : null}
        </View>
        {left}
        <View style={{ flexShrink: 1, gap: 2 }}>
          <Text style={styles.checkLabel}>{label}</Text>
          {sub ? <Text style={styles.rowSub}>{sub}</Text> : null}
        </View>
      </Pressable>
      {right}
    </View>
  );
  if (!children) return row;
  return (
    <View>
      {row}
      <View style={{ paddingLeft: size.check + CHECK_GAP, gap: space.xs }}>{children}</View>
    </View>
  );
}

/** 목록을 기다리는 줄 자리 (웹) */
export function BoneRows({ count = 3 }: { count?: number }) {
  return (['72%', '54%', '64%', '46%'] as const).slice(0, count).map((width) => (
    <View key={width} style={{ gap: space.sm, paddingVertical: space.xs }}>
      <View style={[styles.bone, { width, height: 18 }]} />
      <View style={[styles.bone, { width: '32%', height: 14 }]} />
    </View>
  ));
}

/** 화면 전체를 기다리는 자리. 웹은 이동할 때 본문이 비어 보이지 않게 제목과 줄 자리를 그린다 */
export function Loading() {
  if (WEB) {
    return (
      <Screen>
        <View accessibilityLabel="화면을 불러오고 있어요" accessibilityState={{ busy: true }} style={{ gap: space.xl, paddingTop: space.md }}>
          <View style={[styles.bone, { width: 160, height: 24 }]} />
          <BoneRows count={4} />
        </View>
      </Screen>
    );
  }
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

/** 머리글 위 여백. 시계 줄(안전 영역)이 있으면 그 아래로 바로 붙인다 */
export const useTopGap = () => (useSafeAreaInsets().top ? space.xs : 18);

/** 위 줄: 뒤로 ‹ · 왼쪽 제목 · 오른쪽 자리 */
export function Header({ title, right, back = true, onBack = goBack }: { title: string; right?: ReactNode; back?: boolean; onBack?: () => void }) {
  const top = useTopGap();
  useTabTitle(title);
  return (
    <View style={[styles.header, { paddingTop: top }]}>
      {back ? (
        <Pressable accessibilityRole="button" accessibilityLabel="뒤로" onPress={onBack} hitSlop={10} style={styles.headerBack}>
          <Icon name="back" />
        </Pressable>
      ) : null}
      <Text accessibilityRole="header" style={styles.headerTitle} numberOfLines={1}>
        {title}
      </Text>
      {right}
    </View>
  );
}

/** 헤더 오른쪽 글 버튼 ('+ 등록' · '초기화') */
export function HeaderAction({ label, onPress, disabled, busy }: { label: string; onPress: () => void; disabled?: boolean; busy?: boolean }) {
  const off = disabled || busy;
  return (
    <Pressable accessibilityRole="button" accessibilityState={{ disabled: off, busy }} disabled={off} onPress={onPress} hitSlop={10} style={[styles.headerAction, disabled && styles.off]}>
      {busy ? <ActivityIndicator color={color.text} /> : <Text style={styles.headerNote}>{label}</Text>}
    </Pressable>
  );
}

/** 헤더 오른쪽 글 ('1 / 3') */
export function HeaderNote({ children }: { children: ReactNode }) {
  return <Text style={[styles.headerNote, styles.headerNotePad]}>{children}</Text>;
}

/** 탭 화면 위 줄: 왼쪽 이름 + 오른쪽 자리. brand는 'SCENE.' */
export function TopBar({ title, brand, tight, onTitle, right }: { title: string; brand?: boolean; /** 바로 아래에 바꾸기가 붙는 화면 */ tight?: boolean; onTitle?: () => void; right?: ReactNode }) {
  const top = useTopGap();
  useTabTitle(brand ? '홈' : title);
  return (
    <View style={[styles.topBar, { paddingTop: top }, tight && { marginBottom: 0 }]}>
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
export function FloatingButton({ label, icon = 'plus', onPress }: { label: string; icon?: IconName; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" onPress={onPress} style={({ pressed }) => [styles.fab, pressed && styles.pressed]}>
      <Icon name={icon} size={size.iconSm} color={color.onPrimary} />
      <Text style={[type.bodyStrong, { color: color.onPrimary }]}>{label}</Text>
    </Pressable>
  );
}

export const FAB_SPACE = size.fab + space.xxl;

/** 헤더 오른쪽 아이콘 버튼 */
export function IconButton({ icon, name, quiet, onPress }: { icon: IconName; name: string; /** 작고 옅게 (달 · 주 넘기기) */ quiet?: boolean; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={name} onPress={onPress} hitSlop={6} style={[styles.iconButton, quiet && { width: 32 }]}>
      <Icon name={icon} size={quiet ? size.iconSm : size.icon} color={quiet ? color.sub : color.text} />
    </Pressable>
  );
}

/** 바꾸기 (다가오는 | 지난). ink는 고른 쪽이 검정 (탐색 탭의 행사 | 클래스) */
export function Segmented<T extends string>({ options, value, onChange, ink }: { options: readonly { value: T; label: string }[]; value: T; onChange: (value: T) => void; ink?: boolean }) {
  const lines = useShortLines();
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
            style={[styles.segment, on && styles.segmentOn, on && ink && { backgroundColor: color.primary }]}
          >
            <Text numberOfLines={lines} style={[on ? type.segmentOn : type.segment, { textAlign: 'center', color: !on ? color.sub : ink ? color.onPrimary : color.text }]}>{o.label}</Text>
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
      {badge ? <Badge label={badge} /> : right !== undefined ? right : onPress ? <Icon name="next" size={size.iconSm} color={color.faint} /> : <View style={{ width: size.iconSm }} />}
    </Pressable>
  );
}

/** 메뉴 줄 묶음 (옅은 회색 면). 마지막 줄의 선은 면 끝에 가려진다 */
export function MenuCard({ children }: { children: ReactNode }) {
  return (
    <View style={styles.menuCard}>
      <View style={{ marginBottom: -1 }}>{children}</View>
    </View>
  );
}

/** 켜고 끄는 한 줄 */
export function SwitchRow({ label, sub, value, faint, onChange }: { label: string; sub?: string; value: boolean; /** 지금은 소용없는 설정 (바꿀 수는 있다) */ faint?: boolean; onChange: (on: boolean) => void }) {
  return (
    <Pressable accessibilityRole="switch" accessibilityLabel={label} accessibilityState={{ checked: value }} onPress={() => onChange(!value)} style={[styles.switchRow, faint && styles.off]}>
      <View style={{ flex: 1, gap: 2 }}>
        <Text style={type.menu}>{label}</Text>
        {sub ? <Text style={styles.rowSub}>{sub}</Text> : null}
      </View>
      <Text style={[type.tiny, { color: color.sub }]}>{value ? '켜짐' : '꺼짐'}</Text>
      <View style={[styles.track, value && styles.trackOn]}>
        <View style={styles.knob} />
      </View>
    </Pressable>
  );
}

/** 칩으로 고르기. 여러 줄로 넘어간다 */
export function ChipGroup<T extends string | number>({ options, selected, onPick }: { options: readonly { value: T; label: string }[]; selected: readonly T[]; onPick: (value: T) => void }) {
  return (
    <View style={styles.chips}>
      {options.map((o) => (
        <Chip key={o.value} label={o.label} on={selected.includes(o.value)} onPress={() => onPick(o.value)} />
      ))}
    </View>
  );
}

/** 두 줄로 놓인 동그라미 고르기 (보기가 적을 때) */
export function CheckGroup<T extends string | number>({ options, selected, multiple, onPick }: { options: readonly { value: T; label: string }[]; selected: readonly T[]; multiple?: boolean; onPick: (value: T) => void }) {
  return (
    <View style={{ flexDirection: 'row', flexWrap: 'wrap' }}>
      {options.map((o) => {
        const on = selected.includes(o.value);
        return (
          <Pressable key={o.value} accessibilityRole={multiple ? 'checkbox' : 'radio'} accessibilityState={{ checked: on }} onPress={() => onPick(o.value)} style={styles.half}>
            <View style={[styles.circle, styles.circleSm, on && styles.circleOn]}>{on ? <Icon name="check" size={14} color={color.onPrimary} /> : null}</View>
            <Text numberOfLines={2} style={[on ? type.bodyStrong : type.menu, { flexShrink: 1, color: on ? color.text : color.sub }]}>{o.label}</Text>
          </Pressable>
        );
      })}
    </View>
  );
}

/** 보기가 이보다 많으면 칩으로 */
const FEW = 4;

/** 누르면 시트에서 고르고 '확인'으로 닫는 한 줄 */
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
        <Sheet pinned title={label} onClose={() => setOpen(false)}>
          <ScrollView style={{ flexGrow: 0, flexShrink: 1 }}>
            {options.length > FEW ? <ChipGroup options={options} selected={selected} onPick={onPick} /> : <CheckGroup options={options} selected={selected} multiple={multiple} onPick={onPick} />}
          </ScrollView>
          <Button label="확인" onPress={() => setOpen(false)} />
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
        <Sheet pinned title={label} onClose={() => setOpen(false)}>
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

/** 아래에서 올라오는 시트. 배경을 누르면 닫힘. 작은 화면이나 큰 글자에서 넘치면 안이 스크롤된다 */
export function Sheet({ title, message, pinned, onClose, children }: { title: string; message?: string; /** 안에 스크롤이 따로 있고 아래 버튼은 늘 보인다 */ pinned?: boolean; onClose: () => void; children: ReactNode }) {
  useEffect(() => {
    openSheets += 1;
    return () => {
      openSheets -= 1;
    };
  }, []);
  const head = (
    <View style={{ gap: 6 }}>
      <Text style={type.sheetTitle}>{title}</Text>
      {message ? <Text style={[type.prose, { color: color.sub }]}>{message}</Text> : null}
    </View>
  );
  return (
    <Modal transparent visible animationType="fade" onRequestClose={onClose}>
      <KeyboardAvoidingView style={styles.sheetWrap} behavior={AVOID_KEYBOARD}>
        <Pressable accessibilityLabel="닫기" style={[StyleSheet.absoluteFill, { backgroundColor: color.scrim }]} onPress={onClose} />
        <View style={styles.sheet}>
          <View style={styles.handle} />
          {pinned ? (
            <>
              {head}
              {children}
            </>
          ) : (
            <ScrollView alwaysBounceVertical={false} keyboardShouldPersistTaps="handled" style={{ flexGrow: 0, flexShrink: 1 }} contentContainerStyle={{ gap: space.lg }}>
              {head}
              {children}
            </ScrollView>
          )}
        </View>
      </KeyboardAvoidingView>
    </Modal>
  );
}

/** 시트 안의 할 일 한 줄 (앨범에서 선택 · 신고하기). 마지막 줄은 '닫기' */
export function SheetMenuRow({ label, value, icon, danger, last, onPress }: { label: string; /** 오른쪽 작은 글 */ value?: string; /** 줄 끝 */ icon?: IconName; danger?: boolean; last?: boolean; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={value ? `${label}, ${value}` : label} onPress={onPress} style={({ pressed }) => [styles.sheetRow, last && { borderBottomWidth: 0 }, pressed && styles.pressed]}>
      <Text style={[type.bodyStrong, { flex: 1 }, danger && { color: color.danger }]}>{label}</Text>
      {value ? <Text style={[type.caption, { color: color.subStrong, flexShrink: 1, textAlign: 'right' }]}>{value}</Text> : null}
      {icon ? <Icon name={icon} size={18} color={color.sub} /> : null}
    </Pressable>
  );
}

/** 글자를 많이 키우면 오른쪽 배지가 이름을 밀어낸다: 이름 아래로 내린다 */
export const useStacked = () => useWindowDimensions().fontScale > 1.5;

/** 목록 한 줄. plain은 선 없이 촘촘한 줄 (동아리), 배지는 가운데 */
export function Row({ title, sub, left, right, plain, lines = 1, subLines = 1, checked, disabled, onPress }: { plain?: boolean; /** 고르는 줄이면 오른쪽에 동그라미 */ checked?: boolean; /** 고를 수 없는 줄 */ disabled?: boolean; title: string; sub?: string; /** 제목 최대 줄 수 */ lines?: number; subLines?: number; left?: ReactNode; right?: ReactNode; onPress?: () => void }) {
  const under = useStacked() && plain && !!right;
  return (
    <Pressable
      accessibilityRole={checked !== undefined ? 'checkbox' : onPress ? 'button' : undefined}
      accessibilityState={checked !== undefined ? { checked, disabled } : undefined}
      onPress={onPress}
      style={({ pressed }) => [styles.row, plain && styles.rowPlain, disabled && styles.off, pressed && onPress && styles.pressed]}
      disabled={!onPress || disabled}
    >
      {left}
      <View style={styles.rowText}>
        <Text style={type.rowTitle} numberOfLines={lines}>
          {title}
        </Text>
        {sub ? (
          <Text style={styles.rowSub} numberOfLines={subLines}>
            {sub}
          </Text>
        ) : null}
        {under ? <View style={{ alignItems: 'flex-start', paddingTop: space.xs }}>{right}</View> : null}
      </View>
      {under ? null : right ? <View style={[styles.rowRight, (plain || !sub) && { alignSelf: 'center', marginTop: 0 }]}>{right}</View> : checked !== undefined ? (
        <View style={[styles.circle, checked && styles.circleOn, { alignSelf: 'center' }]}>{checked ? <Icon name="check" size={size.iconXs} color={color.onPrimary} /> : null}</View>
      ) : right === undefined && onPress && !left ? <Icon name="next" size={size.iconSm} color={color.faint} /> : null}
    </Pressable>
  );
}

/** 줄 오른쪽 글 ('수정') */
export function RowNote({ children }: { children: ReactNode }) {
  return <Text style={styles.rowNote}>{children}</Text>;
}

/** 이니셜. '2026 U.D.L CUP'처럼 숫자로 시작하면 첫 글자는 U */
const initialOf = (name: string) => [...name.replace(/^[\d\s.,'"()[\]\-]+/, '')][0] ?? [...name][0] ?? '';

/** 동그란 사진 (사람 · 동아리), square는 둥근 네모 (행사 포스터). 없거나 못 불러오면 이니셜, 포스터는 그림 아이콘. 옆에 이름이 있으므로 화면 낭독은 건너뛰고, 원 크기가 정해져 있어 이니셜은 글자 크기 설정을 따르지 않는다 */
export function Avatar({ uri, name, square, size: d = size.thumb }: { uri?: string | null; name: string; square?: boolean; size?: number }) {
  const [failed, setFailed] = useState<string>();
  const round = { width: d, height: d, borderRadius: square ? radius.lg : radius.pill, backgroundColor: square ? color.photo : color.fillStrong };
  if (uri && uri !== failed) {
    // 바탕이 흰 포스터도 끝이 보이게
    return <Image source={{ uri }} onError={() => setFailed(uri)} accessible={false} style={[round, square && { borderWidth: 1, borderColor: color.lineStrong }]} />;
  }
  return (
    <View aria-hidden style={[round, { alignItems: 'center', justifyContent: 'center' }]}>
      {square ? <Icon name="image" size={size.iconMd} color={color.subStrong} /> : <Text allowFontScaling={false} style={[d > 64 ? type.slogan : d < 48 ? type.bodyStrong : type.initial, { color: color.subStrong }]}>{initialOf(name)}</Text>}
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

/** 카드 안 보조 글 */
export function CardSub({ children }: { children: ReactNode }) {
  return <Text style={styles.cardSub}>{children}</Text>;
}

const BADGE = {
  default: { box: { backgroundColor: color.fill }, text: color.sub },
  /** 숫자 */
  count: { box: { backgroundColor: color.fillStrong }, text: color.text },
  /** 사진 위 */
  white: { box: { backgroundColor: color.bg }, text: color.text },
  /** 확정된 것 (예약 확정) */
  strong: { box: { backgroundColor: color.primary }, text: color.onPrimary },
  /** 행사: 신청함 · 오늘 마감 · 마감 가까움 · 보통 */
  applied: { box: { backgroundColor: color.appliedSoft }, text: color.applied },
  urgent: { box: { backgroundColor: color.urgentSoft }, text: color.urgent },
  soon: { box: { backgroundColor: color.soonSoft }, text: color.soon },
  soft: { box: { backgroundColor: color.badgeSoft }, text: color.subStrong },
} as const;

/** 상태 표시 알약 ('예약됨' · '승인 대기') */
export function Badge({ label, tone = 'default', small }: { label: string; tone?: keyof typeof BADGE; /** 행사 줄 */ small?: boolean }) {
  const lines = useShortLines();
  return (
    <View style={[styles.badge, small && styles.badgeSmall, BADGE[tone].box]}>
      <Text numberOfLines={lines} style={[styles.badgeText, small && type.micro, { color: BADGE[tone].text }]}>{label}</Text>
    </View>
  );
}

/** 묶음 제목 + 오른쪽 자리 */
export function Section({ title, right, large, open, onToggle }: { title: string; right?: ReactNode; /** 홈 · 검색 결과 */ large?: boolean; /** onToggle이 있으면 눌러서 접고 편다 */ open?: boolean; onToggle?: () => void }) {
  const name = <Text accessibilityRole={onToggle ? undefined : 'header'} style={[large ? type.sectionLarge : type.section, { flexShrink: 1 }]}>{title}</Text>;
  if (onToggle) {
    return (
      <Pressable accessibilityRole="button" accessibilityLabel={title} accessibilityState={{ expanded: open }} onPress={onToggle} style={({ pressed }) => [styles.section, { flexWrap: 'nowrap' }, pressed && styles.pressed]}>
        {name}
        <Icon name={open ? 'up' : 'down'} size={size.iconSm} color={color.sub} />
      </Pressable>
    );
  }
  return (
    <View style={styles.section}>
      {name}
      {right}
    </View>
  );
}

/** 고르기 칩. icon은 앞 아이콘(필터 버튼, 테두리 모양), removable은 뒤 ×, tag는 고른 칩 안의 표시('주 장르') */
export function Chip({ label, name, on, icon, tag, removable, onPress, disabled }: { tag?: string; icon?: IconName; removable?: boolean; label: string; /** 화면 낭독 이름 */ name?: string; on?: boolean; onPress?: () => void; disabled?: boolean }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={name ?? (tag ? `${label}, ${tag}` : label)}
      accessibilityState={{ selected: on, disabled }}
      onPress={disabled ? undefined : onPress}
      style={[styles.chip, icon && styles.chipOutline, on && styles.chipOn, disabled && styles.off]}
    >
      {icon ? <Icon name={icon} size={18} /> : null}
      <Text style={[icon || on ? type.labelStrong : type.label, { color: on ? color.onPrimary : icon ? color.text : color.subStrong }]}>{label}</Text>
      {tag ? (
        <View style={styles.chipTag}>
          <Text style={type.micro}>{tag}</Text>
        </View>
      ) : null}
      {removable ? <Icon name="close" size={14} color={on ? color.onPrimary : color.sub} /> : null}
    </Pressable>
  );
}

/**
 * 비어 있음. title이 있으면 화면 하나를 채우는 큰 모양(제목 + 설명 + 버튼),
 * 없으면 목록 안 한 줄
 */
export function Empty({ children, title, icon, action }: { children?: ReactNode; title?: string; /** 제목 위 선 아이콘 */ icon?: IconName; action?: ReactNode }) {
  if (!title) {
    return <Text style={styles.emptyLine}>{children}</Text>;
  }
  return (
    <View style={styles.empty}>
      {icon ? <Icon name={icon} size={32} color={color.subStrong} /> : null}
      <Text accessibilityRole="header" style={[type.section, styles.middle]}>{title}</Text>
      {children ? <Text style={[type.note, styles.middle, { color: color.sub }]}>{children}</Text> : null}
      {action ? <View style={styles.emptyAction}>{action}</View> : null}
    </View>
  );
}

/** 불러오기 실패 + 다시 시도 */
export function ErrorState({ title = '불러오지 못했어요', message, onRetry }: { title?: string; message?: string; onRetry?: () => void }) {
  return (
    <Empty title={title} action={onRetry ? <Button label="다시 시도" onPress={onRetry} /> : undefined}>
      {message ?? '잠시 뒤 다시 시도해 주세요.'}
    </Empty>
  );
}

/** 입력 · 고르기 묶음 이름 (Field 이름과 같은 모양) */
export function Label({ children }: { children: ReactNode }) {
  return <Text style={styles.label}>{children}</Text>;
}

/** 검색칸: 회색 채움 + 돋보기. 글이 있으면 지우기 */
export function SearchField(props: TextInputProps) {
  return (
    <View style={styles.search}>
      <Icon name="search" size={size.iconSm} />
      <TextInput returnKeyType="search" {...props} style={styles.searchInput} />
      {props.value ? (
        <Pressable accessibilityRole="button" accessibilityLabel="검색어 지우기" onPress={() => props.onChangeText?.('')} style={styles.searchClear}>
          <Icon name="close" size={18} color={color.sub} />
        </Pressable>
      ) : null}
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

type Question = { title: string; message: string; ok: string; tone: 'danger' | 'primary'; cancel: string; answer: (ok: boolean) => void };
let ask: ((q: Question) => void) | undefined;

/** 확인 창 (ST-04). 빨강(danger)은 지우기와 탈퇴에만. 시트가 떠 있으면 그 위에 그릴 수 없어 시스템 창으로 묻는다 */
export function confirm(title: string, message: string, ok = '확인', tone: Question['tone'] = 'primary', cancel = '돌아가기'): Promise<boolean> {
  return new Promise((resolve) => {
    if (ask && openSheets === 0) {
      ask({ title, message, ok, tone, cancel, answer: resolve });
    } else if (Platform.OS === 'web') {
      resolve(window.confirm(`${title}\n\n${message}`));
    } else {
      Alert.alert(title, message, [
        { text: cancel, style: 'cancel', onPress: () => resolve(false) },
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
        {/* 작은 화면이나 큰 글자에서 넘치면 스크롤된다 */}
        <ScrollView alwaysBounceVertical={false} style={{ flexGrow: 0, flexShrink: 1 }} contentContainerStyle={{ gap: space.sm }}>
          <Text style={type.sheetTitle}>{question.title}</Text>
          <Text style={[type.prose, { color: color.sub }]}>{question.message}</Text>
          <View style={styles.dialogButtons}>
            <View style={styles.fill}>
              <Button small variant="secondary" label={question.cancel} onPress={() => close(false)} />
            </View>
            <View style={styles.fill}>
              <Button small variant={question.tone} label={question.ok} onPress={() => close(true)} />
            </View>
          </View>
        </ScrollView>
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
  loginLogo: { position: 'absolute', left: space.lg - 7, top: 0, bottom: 0, width: size.iconSm + 14, alignItems: 'center', justifyContent: 'center', overflow: 'hidden' },
  loginMark: { width: size.iconSm, height: size.iconSm },
  /** 글자를 키워도 로고와 겹치지 않는다 */
  loginLabel: { paddingHorizontal: space.xl },
  fill: { flex: 1 },
  screen: { flex: 1, backgroundColor: color.bg },
  body: { flex: 1, paddingHorizontal: space.page, paddingBottom: space.lg, gap: space.lg, maxWidth: 480, width: '100%', alignSelf: 'center' },
  footer: { paddingHorizontal: space.page, gap: space.sm, maxWidth: 480, width: '100%', alignSelf: 'center' },
  footerBar: { paddingTop: space.md, borderTopWidth: 1, borderTopColor: color.lineStrong },
  center: { flex: 1, alignItems: 'center', justifyContent: 'center', backgroundColor: color.bg },
  sub: { ...type.body, color: color.sub },
  error: { ...type.caption, color: color.danger },
  hint: { ...type.caption, color: color.sub },
  label: { ...type.captionStrong, color: color.sub },
  off: { opacity: 0.4 },
  pressed: { opacity: 0.7 },

  // 큰 글자에서는 글을 따라 높아진다
  button: { minHeight: size.button, flexDirection: 'row', gap: space.sm, paddingVertical: space.sm, borderRadius: radius.lg, alignItems: 'center', justifyContent: 'center', paddingHorizontal: space.lg },

  buttonSm: { minHeight: size.buttonMd, borderRadius: radius.field },
  buttonBar: { minHeight: size.buttonBar, borderRadius: 14 },

  // 한 줄 입력에 lineHeight를 주면 iOS에서 글이 위로 붙는다
  inputText: { fontFamily: type.input.fontFamily, fontSize: type.input.fontSize, letterSpacing: type.input.letterSpacing, color: color.text },
  field: { gap: space.sm },
  input: { height: size.field, borderRadius: radius.field, paddingHorizontal: 18, ...(WEB ? { backgroundColor: color.bg, borderWidth: 1, borderColor: color.control } : { backgroundColor: color.fill, borderWidth: 1.5, borderColor: color.fill }) },
  // 더 길어지면 칸 안에서 스크롤한다 (끝없이 자라면 쓰는 줄이 키보드 뒤로 숨는다)
  count: { ...type.tinySub, position: 'absolute', right: space.lg, bottom: 10, color: color.sub },
  inputMulti: { height: undefined, minHeight: 112, maxHeight: 240, paddingTop: space.lg, paddingBottom: 30, textAlignVertical: 'top', lineHeight: 24 },
  inputFocus: { borderColor: color.accent },
  inputError: { borderColor: color.danger },

  checkRow: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', minHeight: 46, gap: space.md },
  checkHit: { minHeight: size.touch, flexDirection: 'row', alignItems: 'center', gap: CHECK_GAP, flexShrink: 1 },
  circle: {
    width: size.check,
    height: size.check,
    borderRadius: size.check / 2,
    borderWidth: 1.5,
    borderColor: color.outline,
    backgroundColor: color.surface,
    alignItems: 'center',
    justifyContent: 'center',
  },
  circleOn: { backgroundColor: color.primary, borderColor: color.primary },
  checkLabel: { ...type.menu, flexShrink: 1 },

  header: { flexDirection: 'row', alignItems: 'center', gap: 2, marginBottom: space.xs },
  // 화살표가 본문 왼쪽 선에 맞게 누르는 자리를 밖으로 뺀다
  headerBack: { width: size.touch, height: size.touch, marginLeft: -10, alignItems: 'center', justifyContent: 'center' },
  headerTitle: { ...type.headerTitle, flex: 1, minHeight: size.touch, lineHeight: size.touch },

  headerAction: { minHeight: size.touch, justifyContent: 'center', paddingRight: space.xs },
  headerNote: { ...type.labelStrong, color: color.text },
  headerNotePad: { paddingRight: space.xs },
  topBar: { flexDirection: 'row', alignItems: 'center', gap: space.xs, marginBottom: space.xs },
  topTitle: { flex: 1, minHeight: size.touch, justifyContent: 'center' },
  fab: { position: 'absolute', right: space.page, bottom: space.xl, flexDirection: 'row', alignItems: 'center', gap: space.sm, minHeight: size.fab, paddingVertical: space.xs, paddingLeft: 18, paddingRight: 22, borderRadius: radius.pill, backgroundColor: color.primary },
  iconButton: { width: size.touch, height: size.touch, alignItems: 'center', justifyContent: 'center' },

  segmented: { flexDirection: 'row', minHeight: 44, borderRadius: radius.pill, backgroundColor: color.fill, padding: 4 },
  segment: { flex: 1, paddingVertical: space.xs, borderRadius: radius.pill, alignItems: 'center', justifyContent: 'center' },
  segmentOn: { backgroundColor: color.bg },

  info: { flexDirection: 'row', alignItems: 'center', gap: space.sm, minHeight: 54, paddingVertical: space.md, borderBottomWidth: 1, borderBottomColor: color.line },
  infoValue: { ...type.label, lineHeight: 20, color: color.sub, flex: 1, textAlign: 'right' },
  bone: { borderRadius: radius.sm, backgroundColor: color.fill },
  menuCard: { borderRadius: radius.xl, backgroundColor: color.surface, paddingHorizontal: space.lg, overflow: 'hidden' },
  switchRow: { flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 64, paddingVertical: space.md },
  track: { width: 48, height: 28, borderRadius: radius.pill, backgroundColor: color.fillStrong, padding: 3, alignItems: 'flex-start' },
  trackOn: { backgroundColor: color.primary, alignItems: 'flex-end' },
  knob: { width: 22, height: 22, borderRadius: radius.pill, backgroundColor: color.bg },

  dialogWrap: { alignItems: 'center', justifyContent: 'center', padding: space.page },
  dialog: { width: '100%', maxWidth: 400, maxHeight: '90%', borderRadius: radius.xl, backgroundColor: color.bg, padding: space.page },
  dialogButtons: { flexDirection: 'row', gap: space.sm, paddingTop: space.lg },

  sheetWrap: { flex: 1, justifyContent: 'flex-end' },
  sheet: {
    backgroundColor: color.bg,
    paddingHorizontal: space.page,
    paddingTop: space.md,
    paddingBottom: space.xxl,
    gap: space.lg,
    borderTopLeftRadius: radius.sheet,
    borderTopRightRadius: radius.sheet,
    maxWidth: 480,
    maxHeight: '90%',
    width: '100%',
    alignSelf: 'center',
  },

  handle: { alignSelf: 'center', width: 40, height: 4, borderRadius: radius.pill, backgroundColor: color.outline },

  sheetRow: { minHeight: 52, flexDirection: 'row', alignItems: 'center', gap: space.sm, borderBottomWidth: 1, borderBottomColor: color.line },

  row: { flexDirection: 'row', alignItems: 'center', gap: space.lg, minHeight: 76, paddingVertical: 10, borderBottomWidth: 1, borderBottomColor: color.line },
  rowPlain: { gap: 14, minHeight: 64, borderBottomWidth: 0 },
  rowText: { flex: 1, gap: 2 },
  rowSub: { ...type.rowSub, color: color.sub },
  // 배지 · 글은 제목 줄에 맞춘다
  rowRight: { alignSelf: 'flex-start', marginTop: 6, minHeight: 22, justifyContent: 'center' },
  rowNote: { ...type.captionStrong, color: color.sub },

  card: { backgroundColor: color.surface, borderRadius: radius.xl, padding: space.xl, gap: space.xs },
  cardSub: { ...type.rowSub, color: color.sub },

  badge: { minHeight: size.badge, paddingVertical: 2, borderRadius: radius.pill, paddingHorizontal: 14, justifyContent: 'center', alignSelf: 'flex-start' },
  badgeSmall: { minHeight: 22, paddingHorizontal: 8 },
  badgeText: type.tiny,

  section: { flexWrap: 'wrap', flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', paddingTop: space.lg, paddingBottom: 10 },

  chip: { flexDirection: 'row', alignItems: 'center', justifyContent: 'center', gap: 6, minHeight: size.chip, paddingVertical: space.xs, minWidth: size.touch, paddingHorizontal: 15, borderRadius: radius.pill, backgroundColor: color.fill },
  chipOutline: { backgroundColor: color.bg, borderWidth: 1, borderColor: color.outline, paddingHorizontal: 12 },
  chipOn: { backgroundColor: color.primary },
  chipTag: { borderRadius: radius.pill, backgroundColor: color.bg, paddingHorizontal: 7, paddingVertical: 1 },
  chips: { flexDirection: 'row', flexWrap: 'wrap', columnGap: 8, rowGap: 6 },
  half: { width: '50%', minHeight: size.touch, flexDirection: 'row', alignItems: 'center', gap: 10, paddingRight: space.sm },
  circleSm: { width: 22, height: 22 },

  search: { flexDirection: 'row', alignItems: 'center', gap: space.sm, height: 48, borderRadius: radius.field, backgroundColor: color.fill, paddingHorizontal: 14 },
  searchClear: { width: size.touch, height: size.touch, marginRight: -14, alignItems: 'center', justifyContent: 'center' },
  searchInput: { flex: 1, height: '100%', fontSize: type.label.fontSize },
  step: { width: size.touch, height: size.touch, borderRadius: radius.pill, backgroundColor: color.fill, alignItems: 'center', justifyContent: 'center' },
  stepOff: { opacity: 0.3 },
  emptyLine: { ...type.body, color: color.sub, textAlign: 'center', paddingVertical: space.xxl },
  // 남은 자리의 한가운데. 스크롤 안에서는 자리를 스스로 갖는다
  empty: { flexGrow: 1, minHeight: 320, alignItems: 'center', justifyContent: 'center', gap: space.sm, paddingVertical: space.xxl },
  middle: { textAlign: 'center' },
  emptyAction: { minWidth: 200, paddingTop: space.md, gap: space.sm },
});
