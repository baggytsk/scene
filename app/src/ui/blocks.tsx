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
 * 동아리의 머리: 커버 한 장과 그 아래 이름. 대표 사진이 자리를 채우고(없으면 이니셜만 있는 낮은 띠), 사진(로고일 때가 많다)을 가리는 것은 얹지 않는다.
 * 상태와 관리 버튼은 이름 오른쪽에 둔다
 */
export function ClubHead({ photo, preview, name, sub, right, low, onPhoto, onName }: {
  photo?: string | null;
  /** 큰 사진이 오기 전에 깔아 두는 작은 사진 */
  preview?: string | null;
  name: string;
  sub: string;
  /** 이름 오른쪽 (상태 배지 · 관리 버튼) */
  right?: ReactNode;
  /** 낮은 커버 (내 동아리 홈) */
  low?: boolean;
  /** 사진을 누르면 (크게 보기) */
  onPhoto?: () => void;
  /** 이름을 누르면 (동아리 바꾸기). 있으면 이름 옆에 ⌄ */
  onName?: () => void;
}) {
  const [failed, setFailed] = useState<string>();
  const uris = [...new Set([preview, photo])].filter((uri): uri is string => !!uri && uri !== failed);
  return (
    <View style={{ gap: 14 }}>
      {uris.length ? (
        <Pressable accessibilityRole={onPhoto ? 'imagebutton' : undefined} accessibilityLabel={onPhoto ? '대표 사진 크게 보기' : undefined} disabled={!onPhoto} onPress={onPhoto} style={[styles.cover, low && styles.coverLow, { overflow: 'hidden' }]}>
          {uris.map((uri) => (
            <Image key={uri} source={{ uri }} onError={() => setFailed(uri)} style={StyleSheet.absoluteFill} />
          ))}
          <View style={[StyleSheet.absoluteFill, styles.photoEdge, { borderRadius: radius.sheet }]} />
        </Pressable>
      ) : (
        <View style={[styles.cover, styles.coverEmpty]}>
          <Avatar name={name} size={52} />
        </View>
      )}
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md }}>
        <Pressable accessibilityRole={onName ? 'button' : 'header'} accessibilityHint={onName && '다른 동아리로 바꾸기'} disabled={!onName} onPress={onName} style={{ flex: 1, gap: space.xs }}>
          <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.sm }}>
            <Text style={[type.coverTitle, { flexShrink: 1 }]} numberOfLines={onName ? 2 : 3}>
              {name}
            </Text>
            {onName ? <Icon name="down" size={size.iconMd} color={color.subStrong} /> : null}
          </View>
          <Text style={[type.rowSub, { color: color.sub }]}>{sub}</Text>
        </Pressable>
        {right}
      </View>
    </View>
  );
}

/**
 * 행사 상세의 머리. 포스터 한 장을 자르지 않고 담고, 상태 · 장수 · 출처는 포스터를 가리지 않게 그 아래 양쪽에, 제목(children)은 그다음에 둔다.
 * 여러 장이면 첫 장만 보이고 나머지는 눌러서 본다. 포스터가 없으면 제목부터 시작하고 상태 · 출처는 제목 아래로 간다
 */
export function EventHead({ photo, count = 1, badge, source, onPhoto, children }: { children: ReactNode; photo?: string; count?: number; badge?: string; /** 출처 링크 */ source?: { label: string; onPress: () => void }; onPhoto: () => void }) {
  const [failed, setFailed] = useState<string>();
  const [room, setRoom] = useState(0);
  const [ratio, setRatio] = useState<number>();
  const shown = photo && photo !== failed ? photo : undefined;
  const many = !!shown && count > 1;
  const pills = badge || many || source ? (
    <View style={[styles.coverLine, { gap: space.sm }]}>
      <View style={{ flexDirection: 'row', gap: space.sm }}>
        {badge ? <CoverPill label={badge} /> : null}
        {many ? <CoverPill icon label={`${count}장`} /> : null}
      </View>
      {source ? (
        <Pressable accessibilityRole="link" onPress={source.onPress} hitSlop={8} style={({ pressed }) => pressed && { opacity: 0.7 }}>
          <CoverPill label={source.label} />
        </Pressable>
      ) : null}
    </View>
  ) : null;
  if (!shown) {
    return (
      <View style={{ gap: 14 }}>
        {children}
        {pills}
      </View>
    );
  }
  // 비율을 알기 전에는 자리 전체에 맞춰 두고, 알면 사진 크기의 둥근 카드로
  const fitted = ratio && room ? { width: Math.min(room, COVER_PHOTO * ratio), height: Math.min(COVER_PHOTO, room / ratio) } : { width: room, height: COVER_PHOTO };
  return (
    <View onLayout={(e) => setRoom(e.nativeEvent.layout.width)} style={{ gap: 14 }}>
      <Pressable accessibilityRole="imagebutton" accessibilityLabel="포스터 크게 보기" onPress={onPhoto} style={{ alignSelf: 'center' }}>
        <Image source={{ uri: shown }} resizeMode="contain" onLoad={(e) => setRatio(ratioOf(e.nativeEvent.source))} onError={() => setFailed(shown)} style={[fitted, { borderRadius: radius.lg }]} />
        {ratio ? <View pointerEvents="none" style={[StyleSheet.absoluteFill, styles.photoEdge]} /> : null}
      </Pressable>
      {pills}
      {children}
    </View>
  );
}

function CoverPill({ label, icon }: { label: string; icon?: boolean }) {
  return (
    <View style={styles.coverPill}>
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
      <Icon name={on && icon === 'heart' ? 'heartOn' : icon} size={size.icon} />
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

  cover: { height: 128, borderRadius: radius.sheet, backgroundColor: color.photo, padding: space.lg },
  coverLine: { flexDirection: 'row', justifyContent: 'space-between' },
  coverPill: { flexDirection: 'row', alignItems: 'center', gap: space.xs, height: size.badge, borderRadius: radius.pill, paddingHorizontal: space.md, backgroundColor: color.fill },
  coverLow: { height: 104 },
  coverEmpty: { height: 76, paddingVertical: 0, justifyContent: 'center', backgroundColor: color.fill },
  // 바탕이 흰 포스터도 끝이 보이게
  photoEdge: { borderRadius: radius.lg, borderWidth: 1, borderColor: color.lineStrong },

  cards: { flexDirection: 'row', flexWrap: 'wrap', gap: 10 },
  infoCard: { flexGrow: 1, flexBasis: '45%', minHeight: 76, borderRadius: radius.xl, backgroundColor: color.surface, paddingHorizontal: space.lg, paddingVertical: 13, gap: 6 },

  radio: { flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 72, paddingHorizontal: space.lg, paddingVertical: space.md, borderRadius: radius.lg },
  radioCircle: { width: 24, height: 24, borderRadius: radius.pill, borderWidth: 1, borderColor: color.outline, backgroundColor: color.surface, alignItems: 'center', justifyContent: 'center' },
  radioDot: { width: 14, height: 14, borderRadius: radius.pill, backgroundColor: color.primary },

  band: { flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 58, borderRadius: 18, backgroundColor: color.fill, paddingHorizontal: space.xl, paddingVertical: 10 },
  roundItem: { flex: 1, alignItems: 'center', gap: 2 },
  countAction: { minWidth: 112, minHeight: size.touch, flexDirection: 'row', alignItems: 'center', gap: space.sm },

  boneRow: { flexDirection: 'row', alignItems: 'center', gap: space.lg, minHeight: 76, borderBottomWidth: 1, borderBottomColor: color.line },
  bonePic: { width: size.thumb, height: size.thumb, borderRadius: radius.lg, backgroundColor: color.fill },
});
