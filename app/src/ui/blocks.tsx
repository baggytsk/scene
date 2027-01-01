import { useState, type ComponentProps, type ReactNode } from 'react';
import { Image, Platform, Pressable, ScrollView, StyleSheet, View, useWindowDimensions } from 'react-native';
import { addDays, monthDay, monthOf, todaySeoul, weekday, weekdayName } from '../reservation/seoul';
import { Avatar, Badge, Icon, Text, useStacked, type IconName } from './kit';
import { color, radius, size, space, type } from './tokens';

/** kit의 부품을 엮은 화면 조각 (그레이스케일 화면 12/24) */

/** 동그란 면 + 아이콘. on은 잉크 (새 알림) */
export function IconCircle({ icon, on, size: d = size.touch, dot }: { icon: IconName; on?: boolean; size?: number; dot?: boolean }) {
  return (
    <View style={[styles.circle, { width: d, height: d }, on && { backgroundColor: color.primary }]}>
      <Icon name={icon} size={d > 60 ? 32 : size.iconMd} color={on ? color.onPrimary : color.text} />
      {dot ? <View style={styles.dot} /> : null}
    </View>
  );
}

/** 날짜 칸: '19 토요일'. 이번 달이 아니면 '1월 일요일' */
export function DateTile({ date }: { date: string }) {
  const day = `${weekdayName(weekday(date))}요일`;
  const label = monthOf(date) === monthOf(todaySeoul()) ? day : `${Number(date.slice(5, 7))}월 ${day}`;
  return (
    <View style={styles.dateTile}>
      <Text style={type.number}>{String(Number(date.slice(8)))}</Text>
      <Text style={[type.tiny, styles.dateDay]} numberOfLines={1}>
        {label}
      </Text>
    </View>
  );
}

/** 화면 폭을 채우는 그림이 있는 스크롤: frame은 바깥 View, content는 contentContainerStyle에. 웹은 새로고침이 있는 ScrollView의 style을 두 번 입혀 바깥 여백을 직접 줄 수 없다 */
export const wide = { frame: { flex: 1, marginHorizontal: -space.page, marginTop: -space.lg }, content: { paddingHorizontal: space.page } } as const;

/** 동아리의 머리: 화면 폭을 채운 대표 사진과 그 아래 이름, 오른쪽에 배지 하나. 사진이 없으면 이름 옆 동그라미. wide.frame 안의 스크롤에 놓는다 */
export function ClubHead({ photo, preview, name, sub, right, onPhoto }: {
  photo?: string | null;
  /** 큰 사진이 오기 전에 깔아 두는 작은 사진 */
  preview?: string | null;
  name: string;
  sub: string;
  right?: ReactNode;
  /** 사진을 누르면 (크게 보기) */
  onPhoto?: () => void;
}) {
  const [failed, setFailed] = useState<string[]>([]);
  const under = useStacked();
  const uris = [...new Set([preview, photo])].filter((uri): uri is string => !!uri && !failed.includes(uri));
  return (
    <View style={{ gap: space.xl }}>
      {uris.length ? (
        <Pressable accessibilityRole={onPhoto ? 'imagebutton' : undefined} accessibilityLabel={onPhoto ? '대표 사진 크게 보기' : undefined} disabled={!onPhoto} onPress={onPhoto} style={styles.cover}>
          {uris.map((uri) => (
            <Image key={uri} source={{ uri }} onError={() => setFailed((list) => [...list, uri])} style={StyleSheet.absoluteFill} />
          ))}
        </Pressable>
      ) : null}
      <View style={[{ flexDirection: 'row', alignItems: 'center', gap: 14 }, !uris.length && { paddingTop: space.xl }]}>
        {uris.length ? null : <Avatar name={name} size={48} />}
        <View style={{ flex: 1, gap: space.xs }}>
          <Text accessibilityRole="header" style={type.title} numberOfLines={3}>
            {name}
          </Text>
          <Text style={[type.rowSub, { color: color.sub }]}>{sub}</Text>
          {under && right ? <View style={{ alignItems: 'flex-start' }}>{right}</View> : null}
        </View>
        {!under && right ? <View style={{ alignSelf: 'flex-start', maxWidth: '45%', paddingTop: 2 }}>{right}</View> : null}
      </View>
    </View>
  );
}

/** 아이콘 네모 + 이름 + 설명 + 배지나 ›. 관리 메뉴와 할 일 줄 */
export function MenuRow({ icon, title, sub, badge, tone, right, last, danger, onPress }: { icon: IconName; title: string; sub?: string; badge?: string; tone?: ComponentProps<typeof Badge>['tone']; /** › 대신 */ right?: ReactNode; /** 묶음의 마지막 줄은 선이 없다 */ last?: boolean; /** 지우기 */ danger?: boolean; onPress?: () => void }) {
  const under = useStacked();
  const mark = badge ? (
    <View>
      <Badge label={badge} tone={tone} />
    </View>
  ) : null;
  return (
    <Pressable accessibilityRole={onPress ? 'button' : undefined} disabled={!onPress} onPress={onPress} style={({ pressed }) => [styles.menuRow, last && { borderBottomWidth: 0 }, pressed && { opacity: 0.7 }]}>
      <View style={styles.menuIcon}>
        <Icon name={icon} size={size.iconSm} color={danger ? color.danger : color.text} />
      </View>
      <View style={{ flex: 1, gap: 2 }}>
        <Text style={[type.bodyStrong, danger && { color: color.danger }]}>{title}</Text>
        {sub ? <Text style={[type.rowSub, { color: color.sub }]}>{sub}</Text> : null}
        {under && mark ? <View style={{ alignItems: 'flex-start', paddingTop: space.xs }}>{mark}</View> : null}
      </View>
      {under ? null : mark}
      {right !== undefined ? right : onPress ? <Icon name="next" size={size.iconSm} color={color.faint} /> : null}
    </Pressable>
  );
}

/** 선 아이콘 + 이름 + 값 + ›. 선 없이 촘촘한 줄 (프로필 · 관리자). 글자를 많이 키우면 값은 이름 아래로 */
export function IconRow({ icon, title, value, danger, onPress }: { icon: IconName; title: string; value?: string; danger?: boolean; onPress: () => void }) {
  const under = useStacked();
  const note = value ? <Text style={[type.label, { color: color.sub, flexShrink: 1 }, !under && { textAlign: 'right', maxWidth: '50%' }]}>{value}</Text> : null;
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={value ? `${title}, ${value}` : title} onPress={onPress} style={({ pressed }) => [styles.iconRow, pressed && { opacity: 0.7 }]}>
      <Icon name={icon} size={size.iconSm} color={danger ? color.danger : color.subStrong} />
      <View style={{ flex: 1, gap: 2 }}>
        <Text style={[type.menu, danger && { color: color.danger }]}>{title}</Text>
        {under ? note : null}
      </View>
      {under ? null : note}
      <Icon name="next" size={size.iconSm} color={color.faint} />
    </Pressable>
  );
}

/** 이름 + 값 + ›. 아이콘과 선이 없는 큰 메뉴 줄 (프로필 · 설정). hot은 처리할 일의 수 */
export function LinkRow({ title, value, hot, danger, onPress }: { title: string; value?: string; hot?: boolean; danger?: boolean; onPress: () => void }) {
  const under = useStacked();
  const note = value ? <Text style={[type.bodyStrong, { color: hot ? color.hot : color.sub, flexShrink: 1 }, !under && { textAlign: 'right', maxWidth: '55%' }]}>{value}</Text> : null;
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={value ? `${title}, ${value}` : title} onPress={onPress} style={({ pressed }) => [styles.linkRow, pressed && { opacity: 0.7 }]}>
      <View style={{ flex: 1, gap: 2 }}>
        <Text style={[type.rowTitle, danger && { color: color.danger }]}>{title}</Text>
        {under ? note : null}
      </View>
      {under ? null : note}
      <Icon name="next" size={size.iconSm} color={color.faint} />
    </Pressable>
  );
}

const STATE = { hot: color.hot, able: color.able, text: color.text, sub: color.sub } as const;

/** 줄 끝의 상태 글. 알약 배지는 행사의 신청 상태에만 쓴다 */
export function StateText({ label, tone = 'sub' }: { label: string; tone?: keyof typeof STATE }) {
  return <Text style={[type.captionStrong, { color: STATE[tone] }]}>{label}</Text>;
}

/** 밑줄로 고르는 줄 (주 · 요일 · 게시판 카테고리 · 연습실). 화면 폭을 채우고 넘치면 옆으로 민다. right는 오른쪽에 붙박이 */
export function UnderTabs<T extends string | number>({ items, value, onChange, right }: { items: readonly { value: T; label: string; /** 화면 낭독 이름 */ name?: string; /** 안에 든 것이 없다 */ quiet?: boolean }[]; value: T; onChange: (value: T) => void; right?: ReactNode }) {
  return (
    <View style={styles.underTabs}>
      <ScrollView horizontal showsHorizontalScrollIndicator={false} style={{ flex: 1 }} contentContainerStyle={{ gap: space.xl, paddingHorizontal: space.page }}>
        {items.map((i) => {
          const on = i.value === value;
          return (
            <Pressable key={i.value} accessibilityRole="tab" accessibilityLabel={i.name} accessibilityState={{ selected: on }} onPress={() => onChange(i.value)} hitSlop={{ left: 8, right: 8 }} style={[styles.underTab, on && { borderBottomColor: color.text }]}>
              <Text style={[type.bodyStrong, { color: on ? color.text : i.quiet ? color.faint : color.sub }]}>{i.label}</Text>
            </Pressable>
          );
        })}
      </ScrollView>
      {right ? <View style={{ paddingRight: space.page, paddingLeft: space.sm }}>{right}</View> : null}
    </View>
  );
}

/** 묶음 사이의 얇은 선. 줄마다 긋지 않고 내용이 바뀌는 곳에만. 아래에 오는 묶음 제목이 여백을 갖고 있어 아래쪽은 조금 줄인다 */
export function Divider({ flat }: { /** 아래가 제목 없는 줄 */ flat?: boolean }) {
  return <View style={{ height: 1, marginBottom: flat ? 0 : -space.sm, backgroundColor: color.lineStrong }} />;
}

/** 왼쪽 날짜, 오른쪽 일정 이름과 설명 */
export function DateLine({ date, title, sub, onPress }: { date: string; title: string; sub?: string; onPress: () => void }) {
  const under = useStacked();
  return (
    <Pressable accessibilityRole="button" onPress={onPress} style={({ pressed }) => [{ flexDirection: under ? 'column' : 'row', minHeight: size.touch, paddingVertical: 9 }, pressed && { opacity: 0.7 }]}>
      <Text style={[type.bodyStrong, { lineHeight: type.rowTitle.lineHeight }, !under && { width: 76 }]}>{date}</Text>
      <View style={!under && { flex: 1 }}>
        <Text style={type.rowTitle} numberOfLines={2}>
          {title}
        </Text>
        {sub ? <Text style={[type.rowSub, { color: color.sub }]}>{sub}</Text> : null}
      </View>
    </Pressable>
  );
}

/** 이름과 값 여러 줄. 선도 상자도 없다 */
export function Facts({ items }: { items: { label: string; value: string }[] }) {
  const under = useStacked();
  return (
    <View style={{ gap: 10 }}>
      {items.map((i) => (
        <View key={i.label} style={{ flexDirection: under ? 'column' : 'row' }}>
          <Text style={[type.label, { color: color.sub, lineHeight: 22 }, !under && { width: 92 }]}>{i.label}</Text>
          <Text style={[type.bodyStrong, { lineHeight: 22 }, !under && { flex: 1 }]}>{i.value}</Text>
        </View>
      ))}
    </View>
  );
}

/** 바탕이 있는 아이콘 메뉴 다섯 칸 (동아리 홈). dot은 새 글. 글자를 많이 키우면 두 칸씩 */
export function TileMenu({ items }: { items: { icon: IconName; label: string; /** 점의 뜻 */ dot?: string; onPress: () => void }[] }) {
  const two = useStacked();
  return (
    <View style={{ flexDirection: 'row', flexWrap: 'wrap', rowGap: space.lg, marginHorizontal: -6 }}>
      {items.map((i) => (
        <Pressable key={i.label} accessibilityRole="button" accessibilityLabel={i.dot ? `${i.label}, ${i.dot}` : i.label} onPress={i.onPress} style={({ pressed }) => [styles.tile, { width: two ? '50%' : `${100 / items.length}%` }, pressed && { opacity: 0.7 }]}>
          <View style={styles.tileIcon}>
            <Icon name={i.icon} size={size.iconMd} color={color.subStrong} />
            {i.dot ? <View style={styles.tileDot} /> : null}
          </View>
          <Text style={[type.tiny, { textAlign: 'center' }]}>{i.label}</Text>
        </Pressable>
      ))}
    </View>
  );
}

/** 회색 상자 안의 이름과 값 */
export function InfoBox({ items }: { items: { label: string; value: string }[] }) {
  return (
    <View style={styles.infoBox}>
      {items.map((i) => (
        <View key={i.label} style={{ gap: space.xs }}>
          <Text style={type.bodyStrong}>{i.label}</Text>
          <Text style={[type.rowSub, { color: color.sub }]}>{i.value}</Text>
        </View>
      ))}
    </View>
  );
}

/** 왼쪽 이름, 오른쪽 값. 아래에 선 */
export function KeyValue({ label, value }: { label: string; value: string }) {
  const under = useStacked();
  return (
    <View style={[styles.keyValue, under && { flexDirection: 'column', alignItems: 'flex-start', gap: space.xs }]}>
      <Text style={[type.rowSub, { color: color.sub }, !under && { width: 108 }]}>{label}</Text>
      <Text style={[type.bodyStrong, !under && { flex: 1 }]}>{value}</Text>
    </View>
  );
}

/**
 * 행사 상세의 포스터. 같은 그림을 흐리게 깐 바탕 위에 원본 비율 그대로 담고, 아래 내용이 둥근 모서리로 겹쳐 올라온다.
 * 여러 장이면 첫 장만 보이고 나머지는 눌러서 본다. 불러오지 못하면 onFail (화면이 일반 머리로 바꾼다)
 */
export function EventPoster({ photo, count = 1, top, onPhoto, onFail }: { photo: string; count?: number; /** 시계 줄 높이 */ top: number; onPhoto: () => void; onFail: () => void }) {
  const [ratio, setRatio] = useState(3 / 4);
  const window = useWindowDimensions();
  const room = Math.min(272, window.width - 88);
  const width = Math.min(room, 360 * ratio);
  return (
    <View style={[styles.posterFrame, { paddingTop: top + 68 }]}>
      <Image source={{ uri: photo }} accessible={false} blurRadius={Platform.OS === 'ios' ? 40 : 18} style={styles.posterBlur} />
      <View style={[StyleSheet.absoluteFill, { backgroundColor: color.posterShade }]} />
      <Pressable accessibilityRole="imagebutton" accessibilityLabel="포스터 크게 보기" onPress={onPhoto} style={styles.posterShadow}>
        <Image source={{ uri: photo }} onLoad={(e) => setRatio(ratioOf(e.nativeEvent.source) ?? 3 / 4)} onError={onFail} style={{ width, height: width / ratio, borderRadius: 14 }} />
      </Pressable>
      {count > 1 ? (
        <View style={styles.posterCount}>
          <Text style={[type.captionStrong, { color: color.onPrimary }]}>{`포스터 ${count}장`}</Text>
        </View>
      ) : null}
    </View>
  );
}

/** 포스터 위의 뒤로와 오른쪽 버튼들 */
export function PosterNav({ top, onBack, children }: { top: number; onBack: () => void; children?: ReactNode }) {
  return (
    <View pointerEvents="box-none" style={[styles.posterNav, { top: top + space.sm }]}>
      <Pressable accessibilityRole="button" accessibilityLabel="뒤로" onPress={onBack} style={({ pressed }) => [styles.posterBack, pressed && { opacity: 0.7 }]}>
        <Icon name="back" color={color.onPrimary} />
      </Pressable>
      <View style={{ flexDirection: 'row', gap: space.sm }}>{children}</View>
    </View>
  );
}

/** 포스터 위의 알약 버튼. white는 관리자에게만 보이는 것 */
export function PosterButton({ icon, label, white, link, onPress }: { icon: IconName; label: string; white?: boolean; link?: boolean; onPress: () => void }) {
  const tint = white ? color.text : color.onPrimary;
  return (
    <Pressable accessibilityRole={link ? 'link' : 'button'} onPress={onPress} style={({ pressed }) => [styles.posterButton, white && { backgroundColor: color.bg }, pressed && { opacity: 0.7 }]}>
      <Icon name={icon} size={size.iconXs} color={tint} />
      <Text style={[type.captionStrong, { color: tint }]}>{label}</Text>
    </Pressable>
  );
}

/** 네모 바탕의 아이콘 */
export function IconTile({ icon, small, tone = 'plain' }: { icon: IconName; small?: boolean; tone?: 'plain' | 'white' | 'instagram' | 'ink' }) {
  const d = small ? 36 : size.touch;
  const look = { plain: [color.fill, color.subStrong], white: [color.bg, color.subStrong], instagram: [color.instagramSoft, color.instagram], ink: [color.primary, color.onPrimary] }[tone];
  return (
    <View style={{ width: d, height: d, borderRadius: small ? 11 : 14, backgroundColor: look[0], alignItems: 'center', justifyContent: 'center' }}>
      <Icon name={icon} size={small ? 18 : size.iconSm} color={look[1]} />
    </View>
  );
}

const ratioOf = (s?: { width: number; height: number }) => (s?.width && s.height ? s.width / s.height : undefined);

/** 하나만 고르는 큰 줄 (신청 종류 · 역할 · 새 소유자). outline은 고른 것에 테두리와 체크 (동아리 관리) */
export function RadioCard({ title, sub, on, outline, disabled, onPress }: { title: string; sub?: string; on: boolean; outline?: boolean; disabled?: boolean; onPress: () => void }) {
  const texts = (
    <View style={{ flex: 1, gap: 2 }}>
      <Text style={[type.bodyStrong, disabled && { color: color.sub }]}>{title}</Text>
      {sub ? <Text style={[type.rowSub, { color: color.sub }]}>{sub}</Text> : null}
    </View>
  );
  return (
    <Pressable
      accessibilityRole="radio"
      accessibilityState={{ checked: on, disabled }}
      accessibilityLabel={[title, sub].filter(Boolean).join(', ')}
      disabled={disabled}
      onPress={onPress}
      style={[styles.radio, outline ? [styles.radioOutline, on && { borderColor: color.primary }] : on && { backgroundColor: color.fill }]}
    >
      {outline ? null : <View style={[styles.radioCircle, on && { backgroundColor: color.bg }]}>{on ? <View style={styles.radioDot} /> : null}</View>}
      {texts}
      {outline ? <View style={{ width: size.iconSm }}>{on ? <Icon name="check" size={size.iconSm} /> : null}</View> : null}
    </Pressable>
  );
}

/** 아래에 나란한 두 버튼 (거절 · 승인). 오른쪽이 조금 넓고, 글자를 많이 키우면 위아래로 */
export function Pair({ left, right }: { left: ReactNode; right: ReactNode }) {
  if (useStacked()) {
    return (
      <>
        {right}
        {left}
      </>
    );
  }
  return (
    <View style={{ flexDirection: 'row', gap: space.sm }}>
      <View style={{ flex: 1 }}>{left}</View>
      <View style={{ flex: 1.4 }}>{right}</View>
    </View>
  );
}

/** 사람 한 명의 머리: 가운데 동그라미와 이름 */
export function PersonHead({ uri, name, sub }: { uri?: string | null; name: string; sub?: string }) {
  return (
    <View style={{ alignItems: 'center', gap: space.xs, paddingVertical: space.sm }}>
      <Avatar uri={uri} name={name} size={80} />
      <Text accessibilityRole="header" style={[type.title, { textAlign: 'center', paddingTop: space.sm }]}>
        {name}
      </Text>
      {sub ? <Text style={[type.rowSub, { color: color.sub, textAlign: 'center' }]}>{sub}</Text> : null}
    </View>
  );
}

/** 알려 주는 띠. ink는 할 일이 있을 때 (승인 대기) */
export function Band({ icon, title, sub, ink, onPress }: { icon?: IconName; title: string; sub?: string; ink?: boolean; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" onPress={onPress} style={({ pressed }) => [styles.band, ink && { backgroundColor: color.primary }, pressed && { opacity: 0.7 }]}>
      {icon ? <Icon name={icon} color={ink ? color.onPrimary : color.text} /> : null}
      <View style={{ flex: 1, gap: 2 }}>
        <Text style={[type.bodyStrong, ink && { color: color.onPrimary }]} numberOfLines={1}>
          {title}
        </Text>
        {sub ? (
          <Text style={[type.tinySub, { color: ink ? color.subOnPrimary : color.sub }]} numberOfLines={1}>
            {sub}
          </Text>
        ) : null}
      </View>
      {ink ? <Icon name="next" size={size.iconSm} color={color.onPrimary} /> : null}
    </Pressable>
  );
}

const BONES = [
  [210, 160],
  [170, 120],
  [230, 180],
] as const;

/** 목록을 불러오는 동안의 뼈대. left: 왼쪽 그림 모양 */
export function ListLoading({ what = '목록을', left }: { what?: string; left?: 'round' | 'square' | 'poster' }) {
  return (
    <View accessibilityLabel={`${what} 불러오고 있어요`} accessibilityState={{ busy: true }}>
      {BONES.map(([title, sub]) => (
        <View key={title} style={styles.boneRow}>
          {left ? <View style={[styles.bonePic, left === 'round' && { borderRadius: radius.pill }, left === 'poster' && { width: size.poster, height: size.posterTall, borderRadius: 10 }]} /> : null}
          <View style={{ gap: 10 }}>
            <View style={{ width: title, height: 18, borderRadius: radius.sm, backgroundColor: color.fillStrong }} />
            <View style={{ width: sub, height: 14, borderRadius: radius.sm, backgroundColor: color.fill }} />
          </View>
        </View>
      ))}
      <Text style={[type.rowSub, { color: color.sub, paddingTop: space.sm }]}>{`${what} 불러오고 있어요.`}</Text>
    </View>
  );
}

/** 다 됐다는 화면 · 볼 수 없는 화면: 한가운데 제목과 설명. icon은 볼 수 없는 까닭이 있을 때 */
export function Finished({ icon, title, children, action }: { icon?: IconName; title: string; children?: ReactNode; action?: ReactNode }) {
  return (
    <View style={{ flex: 1, minHeight: 320, alignItems: 'center', justifyContent: 'center', gap: space.sm }}>
      {icon ? (
        <View style={{ paddingBottom: space.md }}>
          <IconCircle icon={icon} size={72} />
        </View>
      ) : null}
      <Text accessibilityRole="header" style={[type.section, { textAlign: 'center' }]}>
        {title}
      </Text>
      {children ? <Text style={[type.note, { textAlign: 'center', color: color.sub }]}>{children}</Text> : null}
      {action ? <View style={{ minWidth: 200, paddingTop: space.md, gap: space.sm }}>{action}</View> : null}
    </View>
  );
}

/** 묶음 제목 오른쪽 '모두 보기' */
export function More({ onPress, label = '모두 보기' }: { onPress: () => void; label?: string }) {
  return (
    <Pressable accessibilityRole="button" onPress={onPress} hitSlop={14}>
      <Text style={[type.caption, { color: color.sub }]}>{label}</Text>
    </Pressable>
  );
}

/** '오늘' · '내일' · '12월 19일' */
export function nearDay(date: string): string {
  const today = todaySeoul();
  return date === today ? '오늘' : date === addDays(today, 1) ? '내일' : monthDay(date);
}

/** 한 묶음만 못 불러왔을 때 그 자리에 */
export function RetryLine({ what, onRetry }: { what: string; onRetry: () => void }) {
  return (
    <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 56 }}>
      <Text style={[type.label, { flex: 1, color: color.sub }]}>{`${what} 불러오지 못했어요`}</Text>
      <More label="다시 시도" onPress={onRetry} />
    </View>
  );
}

/** 줄 앞 아이콘 · 날짜 칸 */
const ICON_BOX = Platform.OS === 'web' ? color.fill : color.surface;

const styles = StyleSheet.create({
  circle: { width: size.touch, height: size.touch, borderRadius: radius.pill, backgroundColor: color.fill, alignItems: 'center', justifyContent: 'center' },
  dot: { position: 'absolute', top: 2, right: 2, width: 9, height: 9, borderRadius: radius.pill, backgroundColor: color.primary },
  dateTile: { width: size.thumb, height: size.thumb, borderRadius: radius.lg, backgroundColor: ICON_BOX, alignItems: 'center', justifyContent: 'center' },
  // '1월 일요일'이 칸보다 조금 넓다
  dateDay: { width: 64, textAlign: 'center', color: color.sub },

  // 바탕이 흰 사진도 끝이 보이게
  cover: { height: 208, marginHorizontal: -space.page, backgroundColor: color.photoEmpty, overflow: 'hidden', borderBottomWidth: 1, borderBottomColor: color.lineStrong },
  menuRow: { flexDirection: 'row', alignItems: 'center', gap: 14, minHeight: 66, paddingVertical: 10, borderBottomWidth: 1, borderBottomColor: color.line },
  iconRow: { flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 52, paddingVertical: space.sm },
  menuIcon: { width: 40, height: 40, borderRadius: radius.md, backgroundColor: ICON_BOX, alignItems: 'center', justifyContent: 'center' },
  infoBox: { borderRadius: radius.xl, backgroundColor: color.surface, paddingHorizontal: 18, paddingVertical: space.lg, gap: space.xl },
  keyValue: { flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 56, paddingVertical: space.md, borderBottomWidth: 1, borderBottomColor: color.line },
  posterFrame: { backgroundColor: color.primary, paddingBottom: 52, alignItems: 'center', overflow: 'hidden' },
  posterBlur: { position: 'absolute', top: -40, right: -40, bottom: -40, left: -40 },
  posterShadow: { borderRadius: 14, shadowColor: color.text, shadowOpacity: 0.38, shadowRadius: 20, shadowOffset: { width: 0, height: 16 } },
  posterCount: { position: 'absolute', right: space.lg, bottom: 36, minHeight: 32, justifyContent: 'center', paddingHorizontal: 14, borderRadius: radius.pill, backgroundColor: color.overPhotoStrong },
  posterNav: { position: 'absolute', left: space.lg, right: space.lg, flexDirection: 'row', justifyContent: 'space-between' },
  posterBack: { width: size.touch, height: size.touch, borderRadius: radius.pill, backgroundColor: color.overPhoto, alignItems: 'center', justifyContent: 'center' },
  posterButton: { minHeight: size.touch, flexDirection: 'row', alignItems: 'center', gap: 6, paddingHorizontal: 14, borderRadius: radius.pill, backgroundColor: color.overPhoto },

  radio: { flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 72, paddingHorizontal: space.lg, paddingVertical: space.md, borderRadius: radius.lg },
  radioOutline: { borderWidth: 1.5, borderColor: 'transparent', backgroundColor: color.surface },
  radioCircle: { width: 24, height: 24, borderRadius: radius.pill, borderWidth: 1, borderColor: color.outline, backgroundColor: color.surface, alignItems: 'center', justifyContent: 'center' },
  radioDot: { width: 14, height: 14, borderRadius: radius.pill, backgroundColor: color.primary },

  band: { flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 58, borderRadius: 18, backgroundColor: color.fill, paddingHorizontal: space.xl, paddingVertical: 10 },
  linkRow: { flexDirection: 'row', alignItems: 'center', gap: 6, minHeight: 52, paddingVertical: space.sm },
  underTabs: { flexDirection: 'row', alignItems: 'center', flexGrow: 0, flexShrink: 0, marginHorizontal: -space.page, borderBottomWidth: 1, borderBottomColor: color.line, backgroundColor: color.bg },
  underTab: { minHeight: size.touch, justifyContent: 'center', borderBottomWidth: 2, borderBottomColor: 'transparent' },
  tile: { alignItems: 'center', gap: 7 },
  tileIcon: { width: 50, height: 50, borderRadius: radius.lg, backgroundColor: color.fill, alignItems: 'center', justifyContent: 'center' },
  tileDot: { position: 'absolute', top: 10, right: 10, width: 7, height: 7, borderRadius: radius.pill, backgroundColor: color.hot },

  boneRow: { flexDirection: 'row', alignItems: 'center', gap: space.lg, minHeight: 76, borderBottomWidth: 1, borderBottomColor: color.line },
  bonePic: { width: size.thumb, height: size.thumb, borderRadius: radius.lg, backgroundColor: color.fill },
});
