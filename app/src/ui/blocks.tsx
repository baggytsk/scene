import { useState, type ReactNode } from 'react';
import { Image, Pressable, StyleSheet, View } from 'react-native';
import { addDays, monthDay, monthOf, todaySeoul, weekday, weekdayName } from '../reservation/seoul';
import { Avatar, Badge, Icon, Text, Title, Sub, type IconName } from './kit';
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

/**
 * 행사 · 동아리 화면의 머리. 사진은 오른쪽 동그라미에 담는다 (글자가 사진에 묻히지 않게).
 * onPhoto가 있으면 눌러서 크게 본다
 */
export function Hero({ photo, name, title = name, sub, badge, corner, emptyLabel = '대표 이미지 없음', photoLabel, photoNote, onPhoto, onTitle, plain }: {
  photo?: string | null;
  /** 이니셜을 뽑을 이름 */
  name: string;
  title?: string;
  sub?: string;
  badge?: string;
  /** 오른쪽 위 버튼 (관리) */
  corner?: ReactNode;
  emptyLabel?: string;
  photoLabel?: string;
  /** 작은 동그라미의 글 ('3장') */
  photoNote?: string;
  onPhoto?: () => void;
  /** 이름을 누르면 (동아리 바꾸기). 있으면 이름 옆에 ⌄ */
  onTitle?: () => void;
  /** 사진이 없을 때 장식 없이 이니셜만 (내 동아리 홈) */
  plain?: boolean;
}) {
  const [failed, setFailed] = useState<string>();
  const shown = photo && photo !== failed ? photo : undefined;
  const bare = plain && !shown;
  const name24 = (
    <Text style={[[...title].length > 12 && !onTitle ? type.initial : styles.heroTitle, { flexShrink: 1 }]} numberOfLines={3}>
      {title}
    </Text>
  );
  return (
    <View style={[styles.hero, bare && { backgroundColor: color.fill }]}>
      {bare ? null : (
        <Pressable accessibilityRole={onPhoto ? 'imagebutton' : undefined} accessibilityLabel={photoLabel} disabled={!onPhoto || !shown} onPress={onPhoto} style={styles.heroArt}>
          <View style={styles.heroBig}>
            {shown ? (
              <Image source={{ uri: shown }} onError={() => setFailed(shown)} style={StyleSheet.absoluteFill} />
            ) : (
              <Text aria-hidden style={[type.slogan, { color: color.subStrong }]}>
                {[...name.replace(/^[\d\s.,'"()[\]-]+/, '')][0] ?? ''}
              </Text>
            )}
          </View>
          <View style={styles.heroSmall}>
            {shown ? photoNote ? <Text style={[type.tiny, { color: color.subStrong }]}>{photoNote}</Text> : <Icon name="image" size={size.iconSm} color={color.subStrong} /> : null}
          </View>
          {shown ? null : <Text style={[type.tiny, styles.heroEmpty]}>{emptyLabel}</Text>}
        </Pressable>
      )}
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: size.badge }}>
        {bare ? <Avatar name={name} size={52} /> : null}
        {badge ? <Badge tone="white" label={badge} /> : null}
      </View>
      <View style={[styles.heroText, bare ? null : { paddingRight: 100 }]} pointerEvents="box-none">
        {onTitle ? (
          <Pressable accessibilityRole="button" accessibilityHint="다른 동아리로 바꾸기" onPress={onTitle} hitSlop={8} style={{ flexDirection: 'row', alignItems: 'center', gap: space.xs }}>
            {name24}
            <Icon name="down" size={size.iconMd} color={color.subStrong} />
          </Pressable>
        ) : (
          name24
        )}
        {sub ? <Text style={[type.rowSub, { color: color.subStrong }]}>{sub}</Text> : null}
      </View>
      {corner ? <View style={styles.heroCorner}>{corner}</View> : null}
    </View>
  );
}

/**
 * 행사 상세의 커버. 포스터 한 장을 자르지 않고 담고, 상태 · 장수 · 출처는 포스터를 가리지 않게 그 아래 양쪽에 둔다.
 * 여러 장이면 첫 장만 보이고 나머지는 눌러서 본다. 없으면 회색 자리 안에 상태를 적는다
 */
export function Cover({ photo, count = 1, badge, source, onPhoto }: { photo?: string; count?: number; badge?: string; /** 출처 링크 */ source?: { label: string; onPress: () => void }; onPhoto: () => void }) {
  const [failed, setFailed] = useState<string>();
  const [room, setRoom] = useState(0);
  const [ratio, setRatio] = useState<number>();
  const shown = photo && photo !== failed ? photo : undefined;
  const pills = (
    <View style={[styles.coverLine, { gap: space.sm }]}>
      <View style={{ flexDirection: 'row', gap: space.sm }}>
        {badge ? <CoverPill label={badge} white={!shown} /> : null}
        {!shown ? <CoverPill icon label="포스터 없음" white /> : count > 1 ? <CoverPill icon label={`${count}장`} /> : null}
      </View>
      {source ? (
        <Pressable accessibilityRole="link" onPress={source.onPress} hitSlop={8} style={({ pressed }) => pressed && { opacity: 0.7 }}>
          <CoverPill label={source.label} white={!shown} />
        </Pressable>
      ) : null}
    </View>
  );
  if (!shown) return <View style={styles.cover}>{pills}</View>;
  // 비율을 알기 전에는 자리 전체에 맞춰 두고, 알면 사진 크기의 둥근 카드로
  const fitted = ratio && room ? { width: Math.min(room, COVER_PHOTO * ratio), height: Math.min(COVER_PHOTO, room / ratio) } : { width: room, height: COVER_PHOTO };
  return (
    <View onLayout={(e) => setRoom(e.nativeEvent.layout.width)} style={{ gap: space.md }}>
      <Pressable accessibilityRole="imagebutton" accessibilityLabel="포스터 크게 보기" onPress={onPhoto} style={{ alignSelf: 'center' }}>
        <Image source={{ uri: shown }} resizeMode="contain" onLoad={(e) => setRatio(ratioOf(e.nativeEvent.source))} onError={() => setFailed(shown)} style={[fitted, { borderRadius: radius.lg }]} />
        {ratio ? <View pointerEvents="none" style={[StyleSheet.absoluteFill, styles.photoEdge]} /> : null}
      </Pressable>
      {badge || count > 1 || source ? pills : null}
    </View>
  );
}

function CoverPill({ label, icon, white }: { label: string; icon?: boolean; white?: boolean }) {
  return (
    <View style={[styles.coverPill, white && { backgroundColor: color.bg }]}>
      {icon ? <Icon name="image" size={size.iconXs} color={color.subStrong} /> : null}
      <Text style={type.tiny}>{label}</Text>
    </View>
  );
}

/** 커버 포스터의 높이 */
const COVER_PHOTO = 220;
const ratioOf = (s?: { width: number; height: number }) => (s?.width && s.height ? s.width / s.height : undefined);

export type Info = { icon: IconName; label: string; value: string; onPress?: () => void; hint?: string };

/** 정보 카드 (한 줄에 둘) */
export function InfoCards({ items }: { items: Info[] }) {
  return (
    <View style={styles.cards}>
      {items.map((i) => (
        <Pressable key={i.label} accessibilityRole={i.onPress ? 'button' : undefined} accessibilityHint={i.hint} disabled={!i.onPress} onPress={i.onPress} style={({ pressed }) => [styles.infoCard, pressed && { opacity: 0.7 }]}>
          <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.sm }}>
            <Icon name={i.icon} size={size.iconSm} color={color.subStrong} />
            <Text style={[type.tiny, { color: color.sub }]}>{i.label}</Text>
          </View>
          <Text style={type.segmentOn}>{i.value}</Text>
        </Pressable>
      ))}
    </View>
  );
}

/** 하나만 고르는 큰 줄 (신청 종류 · 역할 · 새 소유자) */
export function RadioCard({ title, sub, on, disabled, onPress }: { title: string; sub?: string; on: boolean; disabled?: boolean; onPress: () => void }) {
  return (
    <Pressable
      accessibilityRole="radio"
      accessibilityState={{ checked: on, disabled }}
      accessibilityLabel={[title, sub].filter(Boolean).join(', ')}
      disabled={disabled}
      onPress={onPress}
      style={[styles.radio, on && { backgroundColor: color.fill }]}
    >
      <View style={[styles.radioCircle, on && { backgroundColor: color.bg }]}>{on ? <View style={styles.radioDot} /> : null}</View>
      <View style={{ flex: 1, gap: 2 }}>
        <Text style={[type.bodyStrong, disabled && { color: color.sub }]}>{title}</Text>
        {sub ? <Text style={[type.rowSub, { color: color.sub }]}>{sub}</Text> : null}
      </View>
    </Pressable>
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

/** 동그란 메뉴 (내 동아리 홈) */
export function RoundMenu({ items }: { items: { icon: IconName; label: string; sub?: string; onPress: () => void }[] }) {
  return (
    <View style={{ flexDirection: 'row' }}>
      {items.map((i) => (
        <Pressable key={i.label} accessibilityRole="button" onPress={i.onPress} style={({ pressed }) => [styles.roundItem, pressed && { opacity: 0.7 }]}>
          <IconCircle icon={i.icon} size={52} />
          <Text style={[type.captionStrong, { paddingTop: 6 }]}>{i.label}</Text>
          {i.sub ? <Text style={[type.tinySub, { color: color.sub }]}>{i.sub}</Text> : null}
        </Pressable>
      ))}
    </View>
  );
}

const BONES = [
  [210, 160],
  [170, 120],
  [230, 180],
] as const;

/** 목록을 불러오는 동안의 뼈대. left: 왼쪽 그림 모양 */
export function ListLoading({ what = '목록을', left }: { what?: string; left?: 'round' | 'square' }) {
  return (
    <View accessibilityLabel={`${what} 불러오고 있어요`} accessibilityState={{ busy: true }}>
      {BONES.map(([title, sub]) => (
        <View key={title} style={styles.boneRow}>
          {left ? <View style={[styles.bonePic, left === 'round' && { borderRadius: radius.pill }]} /> : null}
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

/** 다 됐다는 화면 · 아무것도 없는 화면의 큰 아이콘 + 제목 + 설명 */
export function Finished({ icon = 'check', title, children, action }: { icon?: IconName; title: string; children?: ReactNode; action?: ReactNode }) {
  return (
    <View style={{ paddingTop: 88, gap: space.sm }}>
      <View style={{ alignSelf: 'center', paddingBottom: space.lg }}>
        <IconCircle icon={icon} size={72} />
      </View>
      <Title>{title}</Title>
      {children ? <Sub>{children}</Sub> : null}
      {action ? <View style={{ paddingTop: space.lg, gap: space.sm }}>{action}</View> : null}
    </View>
  );
}

/** 좋아요 · 댓글 버튼 */
export function CountAction({ icon, label, name, on, onPress }: { icon: IconName; label: string; name?: string; on?: boolean; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={name ?? label} accessibilityState={{ selected: on }} onPress={onPress} style={({ pressed }) => [styles.countAction, pressed && { opacity: 0.7 }]}>
      <Icon name={icon} size={size.icon} color={on ? color.danger : color.text} />
      <Text style={type.labelStrong}>{label}</Text>
    </Pressable>
  );
}

/** 묶음 제목 오른쪽 '모두 보기' */
export function More({ onPress, label = '모두 보기' }: { onPress: () => void; label?: string }) {
  return (
    <Pressable accessibilityRole="button" onPress={onPress} hitSlop={12}>
      <Text style={[type.caption, { color: color.sub }]}>{label}</Text>
    </Pressable>
  );
}

/** '오늘' · '내일' · '12월 19일' */
export function nearDay(date: string): string {
  const today = todaySeoul();
  return date === today ? '오늘' : date === addDays(today, 1) ? '내일' : monthDay(date);
}

const styles = StyleSheet.create({
  circle: { width: size.touch, height: size.touch, borderRadius: radius.pill, backgroundColor: color.fill, alignItems: 'center', justifyContent: 'center' },
  dot: { position: 'absolute', top: 2, right: 2, width: 9, height: 9, borderRadius: radius.pill, backgroundColor: color.primary },
  dateTile: { width: size.thumb, height: size.thumb, borderRadius: radius.lg, backgroundColor: color.surface, alignItems: 'center', justifyContent: 'center' },
  // '1월 일요일'이 칸보다 조금 넓다
  dateDay: { width: 64, textAlign: 'center', color: color.sub },

  hero: { minHeight: 158, borderRadius: radius.sheet, backgroundColor: color.photo, padding: space.xl, paddingTop: 18, justifyContent: 'space-between', gap: space.lg, overflow: 'hidden' },
  heroTitle: { ...type.title, lineHeight: 30 },
  heroText: { gap: 6 },
  heroArt: { position: 'absolute', right: 24, top: 10, width: 108, height: 110 },
  heroBig: { position: 'absolute', left: 0, top: 0, width: 104, height: 104, borderRadius: radius.pill, backgroundColor: color.fillStrong, overflow: 'hidden', alignItems: 'center', justifyContent: 'center', paddingBottom: 16 },
  heroSmall: { position: 'absolute', right: 0, top: 52, width: 58, height: 58, borderRadius: radius.pill, backgroundColor: color.surface, alignItems: 'center', justifyContent: 'center' },
  heroEmpty: { position: 'absolute', left: 0, right: -8, top: 72, textAlign: 'center', color: color.subStrong },
  heroCorner: { position: 'absolute', right: 20, top: 12 },

  cover: { height: 128, borderRadius: radius.sheet, backgroundColor: color.photo, padding: space.lg },
  coverLine: { flexDirection: 'row', justifyContent: 'space-between' },
  coverPill: { flexDirection: 'row', alignItems: 'center', gap: space.xs, height: size.badge, borderRadius: radius.pill, paddingHorizontal: space.md, backgroundColor: color.fill },
  // 바탕이 흰 포스터도 끝이 보이게
  photoEdge: { borderRadius: radius.lg, borderWidth: 1, borderColor: color.lineStrong },

  cards: { flexDirection: 'row', flexWrap: 'wrap', gap: 10 },
  infoCard: { flexGrow: 1, flexBasis: '45%', minHeight: 84, borderRadius: radius.xl, backgroundColor: color.surface, paddingHorizontal: space.lg, paddingVertical: 13, gap: 6 },

  radio: { flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 72, paddingHorizontal: space.lg, paddingVertical: space.md, borderRadius: radius.lg },
  radioCircle: { width: 24, height: 24, borderRadius: radius.pill, borderWidth: 1, borderColor: color.outline, backgroundColor: color.surface, alignItems: 'center', justifyContent: 'center' },
  radioDot: { width: 14, height: 14, borderRadius: radius.pill, backgroundColor: color.primary },

  band: { flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 58, borderRadius: 18, backgroundColor: color.fill, paddingHorizontal: space.xl, paddingVertical: 10 },
  roundItem: { flex: 1, alignItems: 'center', gap: 2 },
  countAction: { minWidth: 112, minHeight: size.touch, flexDirection: 'row', alignItems: 'center', gap: space.sm },

  boneRow: { flexDirection: 'row', alignItems: 'center', gap: space.lg, minHeight: 76, borderBottomWidth: 1, borderBottomColor: color.line },
  bonePic: { width: size.thumb, height: size.thumb, borderRadius: radius.lg, backgroundColor: color.fill },
});
