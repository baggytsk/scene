import * as Clipboard from 'expo-clipboard';
import { router } from 'expo-router';
import { useEffect, useState, type ReactNode } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import { REGIONS } from '../club/codes';
import { useMe } from '../auth/session';
import { positionLabel } from '../position';
import { Icon, Text, notify, useStacked, type IconName } from '../ui/kit';
import { IconTile } from '../ui/blocks';
import { color, radius, size, space, type } from '../ui/tokens';
import type { EventDetail } from './api';
import { openLink } from './codes';
import { closingLines, contactsOf, mainKind, pairsOf, placeOf, priceRows, qualifiedOf, splitText, textBlocks, whenOf, type TextBlock } from './display';
import { blocksOf, cancelNote, feeNote, lineupOf, seatsOf, viewingNote, type Cast } from './sections';

/** 한 역할에 이보다 많으면 역할 아래에 모아 보인다 */
const MANY = 8;
/** 처음에 보이는 순서와 안내의 수 */
const TIMES_SHOWN = 5;
const NOTES_SHOWN = 4;

/** 위에 붙는 바로 가기에 나오는 덩어리들 */
export function jumpsOf(e: EventDetail, over: boolean): string[] {
  if (!['BATTLE', 'COMPETITION', 'REGULAR_SHOW'].includes(mainKind(e))) return [];
  const t = splitText(e);
  return [!over && priceRows(e).length ? '가격' : '', e.lineup ? '라인업' : '', t?.timetable ? '타임테이블' : '', t?.rule ? '룰' : '', t?.prize ? '상금' : '', e.notes ? '안내' : ''].filter(Boolean);
}

/** 행사 상세의 본문 (앱). 비어 있는 덩어리는 그리지 않는다. 웹은 web/EventSections.tsx */
export function EventSections({ event: e, position, over, onPlace }: { event: EventDetail; /** 자격과 견줄 내 포지션을 보인다 */ position?: boolean; /** 끝났거나 취소된 행사: 가격을 숨긴다 */ over: boolean; /** 덩어리가 놓인 높이 */ onPlace: (title: string, y: number) => void }) {
  const kind = mainKind(e);
  const lesson = kind === 'CLASS' || kind === 'WORKSHOP';
  const prices = over ? [] : priceRows(e);
  const lineup = lineupOf(e.lineup);
  const viewing = [feeNote(e), viewingNote(e)].filter(Boolean).join(' ');
  const text = splitText(e);
  // 나눠 두지 않은 설명은 한 덩어리로
  const whole: TextBlock[] = text ? [] : blocksOf(e.description).map((b) => ({ title: b.title, lines: [...b.items.map((t) => ({ text: t, dot: !!b.title })), ...b.rows.map((r) => ({ text: `${r.label}: ${r.value}`, dot: true }))] }));
  const { hosts, note } = contactsOf(e);
  const part = (title: string, children: ReactNode) => (
    <Part key={title} title={title} onPlace={onPlace}>
      {children}
    </Part>
  );
  return (
    <>
      <Eligibility event={e} position={position} onPlace={onPlace} />
      {prices.length
        ? part(
            lesson ? '수강료' : '가격',
            <>
              {prices.map((p, i) => (
                <View key={i} style={[styles.price, i > 0 && styles.line, i === 0 && { paddingTop: 0 }, i === prices.length - 1 && { paddingBottom: 0 }]}>
                  <View style={{ flex: 1, gap: 2 }}>
                    <Text style={[type.rowTitle, p.state?.tone === 'no' && { color: color.sub }]}>{p.name}</Text>
                    {p.note ? <Text style={[type.caption, { color: color.subStrong }]}>{p.note}</Text> : null}
                  </View>
                  <View style={{ alignItems: 'flex-end', maxWidth: '55%', gap: 2 }}>
                    {p.amount ? <Text style={[type.amount, { textAlign: 'right' }, p.state?.tone === 'no' && { color: color.sub }]}>{p.amount}</Text> : null}
                    {p.state ? <Text style={[type.captionStrong, { textAlign: 'right', color: p.state.tone === 'ok' ? color.able : color.subStrong }]}>{p.state.text}</Text> : null}
                  </View>
                </View>
              ))}
              {viewing ? <Text style={[type.caption, { color: color.sub, paddingTop: space.md }]}>{viewing}</Text> : null}
            </>,
          )
        : null}
      {lineup.length ? part(kind === 'CLASS' ? '강사' : '라인업', lineup.map((c, i) => <CastRow key={i} cast={c} first={i === 0} last={i === lineup.length - 1} />)) : null}
      {text?.intro ? part(lesson ? '수업 소개' : '소개', <Blocks blocks={textBlocks(text.intro)} />) : null}
      {whole.length ? part(lesson ? '수업 소개' : e.source ? '사이드와 룰' : '행사 소개', <Blocks blocks={whole} />) : null}
      {text?.timetable ? part('타임테이블', <Timetable text={text.timetable} />) : null}
      {text?.rule ? part('룰', <Pairs text={text.rule} />) : null}
      {text?.prize ? part('상금', <Pairs text={text.prize} />) : null}
      {e.notes ? part('안내', <Blocks blocks={textBlocks(e.notes)} fold />) : null}
      {part(
        '주최와 문의',
        <>
          {hosts.map((h, i) => (
            <Host key={i} {...h} />
          ))}
          {note ? (
            <Text selectable style={[type.note, { color: color.subStrong, paddingTop: space.sm }]}>
              {`문의: ${note}`}
            </Text>
          ) : null}
          {hosts.some((h) => h.url) ? <Text style={[type.caption, { color: color.sub, paddingTop: space.sm }]}>DM은 인스타그램 프로필에서 보낼 수 있어요.</Text> : null}
        </>,
      )}
    </>
  );
}

/** 큰 덩어리. 사이는 두꺼운 회색 띠 */
function Part({ title, onPlace, children }: { title: string; onPlace: (title: string, y: number) => void; children: ReactNode }) {
  return (
    <View onLayout={(l) => onPlace(title, l.nativeEvent.layout.y)} style={styles.part}>
      <Text accessibilityRole="header" style={[type.sectionLarge, { paddingBottom: 14 }]}>
        {title}
      </Text>
      {children}
    </View>
  );
}

const FIT = {
  ok: { box: { backgroundColor: color.fitSoft }, dot: color.fit, note: color.applied },
  ask: { box: { backgroundColor: color.askSoft }, dot: color.ask, note: color.onAsk },
  plain: { box: { backgroundColor: color.surface }, dot: undefined, note: color.text },
} as const;

function Eligibility({ event: e, position, onPlace }: { event: EventDetail; position?: boolean; onPlace: (title: string, y: number) => void }) {
  const mine = useMe().data?.position;
  const q = qualifiedOf(e, position ? mine : undefined);
  if (!q) return null;
  const look = FIT[q.tone];
  return (
    <Part title="참가 자격" onPlace={onPlace}>
      <View style={[styles.fit, look.box]}>
        {look.dot ? <View style={[styles.fitDot, { backgroundColor: look.dot }]}>{q.tone === 'ok' ? <Icon name="check" size={15} color={color.onPrimary} /> : <Text style={[type.captionStrong, { color: color.onPrimary }]}>!</Text>}</View> : null}
        <View style={{ flex: 1, gap: 2 }}>
          {q.lines.map((l, i) => (
            <Text key={i} selectable style={type.prose}>
              {l}
            </Text>
          ))}
          {q.note ? <Text style={[type.labelStrong, { lineHeight: 22, color: look.note }, q.lines.length > 0 && { paddingTop: 6 }]}>{q.note}</Text> : null}
        </View>
      </View>
      {position && q.position && mine ? <MyPosition label={positionLabel(mine)} /> : null}
    </Part>
  );
}

/** 자격과 견줘 볼 내 포지션. 나만 본다 */
function MyPosition({ label }: { label?: string }) {
  return (
    <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.sm, paddingTop: 10 }}>
      <Text style={[type.captionStrong, { color: color.sub }]}>내 포지션</Text>
      <Text style={[type.captionStrong, { flex: 1 }]}>{label ?? '아직 적지 않았어요'}</Text>
      <Pressable accessibilityRole="button" accessibilityLabel={label ? '내 포지션 수정' : '내 포지션 추가'} onPress={() => router.push('/me/position')} hitSlop={8} style={({ pressed }) => [styles.edit, pressed && { opacity: 0.7 }]}>
        <Text style={type.tiny}>{label ? '수정' : '추가'}</Text>
      </Pressable>
    </View>
  );
}

/** 왼쪽 역할, 오른쪽에 한 줄에 한 사람 */
function CastRow({ cast, first, last }: { cast: Cast; first: boolean; last: boolean }) {
  const under = useStacked();
  const pad = [styles.pair, first && { paddingTop: 0 }, last && { paddingBottom: 0 }];
  const label = cast.label ? <Text style={[type.caption, { color: color.sub, lineHeight: 22 }, !under && { maxWidth: '46%' }]}>{cast.label}</Text> : null;
  if (cast.names.length > MANY) {
    return (
      <View style={[pad, { flexDirection: 'column', gap: space.sm }]}>
        {label}
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 6 }}>
          {cast.names.map((n, i) => (
            <View key={i} style={styles.name}>
              <Text style={type.captionStrong}>{n.team ? `${n.name} (${n.team})` : n.name}</Text>
            </View>
          ))}
        </View>
      </View>
    );
  }
  const right = cast.label && !under ? ({ textAlign: 'right' } as const) : null;
  return (
    <View style={[pad, under && { flexDirection: 'column', gap: 2 }]}>
      {label}
      <View style={under ? null : { flex: 1 }}>
        {cast.names.map((n, i) => {
          // 괄호 안이 명단이면 아래 작은 줄로
          const list = (n.team?.split(',').length ?? 0) > 3;
          return (
            <View key={i}>
              <Text style={[type.bodyStrong, { lineHeight: 22 }, right]}>{n.team && !list ? `${n.name} (${n.team})` : n.name}</Text>
              {list ? <Text style={[type.caption, { color: color.subStrong }, right]}>{n.team}</Text> : null}
            </View>
          );
        })}
      </View>
    </View>
  );
}

/** 룰과 상금: 왼쪽 이름, 오른쪽 값 */
function Pairs({ text }: { text: string }) {
  const under = useStacked();
  const rows = pairsOf(text);
  return rows.map((r, i) => (
    <View key={i} style={[styles.pair, under && { flexDirection: 'column', gap: 2 }, i === 0 && { paddingTop: 0 }, i === rows.length - 1 && { paddingBottom: 0 }]}>
      {r.name ? <Text style={[type.caption, { color: color.sub, lineHeight: 22 }, !under && { maxWidth: '46%' }]}>{r.name}</Text> : null}
      <Text selectable style={[type.labelStrong, { lineHeight: 22 }, !under && { flex: 1 }, !!r.name && !under && { textAlign: 'right' }]}>
        {r.value}
      </Text>
    </View>
  ));
}

/** 시각과 순서를 세로줄로 잇는다 */
function Timetable({ text }: { text: string }) {
  const [open, setOpen] = useState(false);
  const all = pairsOf(text);
  const rows = open ? all : all.slice(0, TIMES_SHOWN);
  return (
    <>
      {rows.map((r, i) => (
        <View key={i} style={{ flexDirection: 'row', gap: 14 }}>
          <View style={{ width: 9, alignItems: 'center' }}>
            {i < rows.length - 1 ? <View style={styles.timeLine} /> : null}
            <View style={[styles.timeDot, i === 0 && { borderColor: color.text }]} />
          </View>
          <View style={{ flex: 1, flexDirection: 'row', flexWrap: 'wrap', columnGap: 14, paddingBottom: i < rows.length - 1 ? space.lg : 0 }}>
            {r.name ? <Text style={[type.label, { lineHeight: 21, minWidth: 104, color: color.sub, fontVariant: ['tabular-nums'] }]}>{r.value}</Text> : null}
            <Text style={[type.labelStrong, { lineHeight: 21, flexShrink: 1 }]}>{r.name ?? r.value}</Text>
          </View>
        </View>
      ))}
      {all.length > TIMES_SHOWN && !open ? <MoreButton label="전체 타임테이블 보기" onPress={() => setOpen(true)} /> : null}
    </>
  );
}

/** 소제목과 글. fold면 네 묶음 뒤는 접는다 */
function Blocks({ blocks, fold }: { blocks: TextBlock[]; fold?: boolean }) {
  const [open, setOpen] = useState(false);
  const shown = fold && !open ? blocks.slice(0, NOTES_SHOWN) : blocks;
  return (
    <View style={{ gap: space.lg }}>
      {shown.map((b, i) => (
        <View key={i} style={{ gap: 6 }}>
          {b.title ? <Text style={[type.labelStrong, { lineHeight: 21 }]}>{b.title}</Text> : null}
          {b.lines.map((l, k) =>
            l.dot ? (
              <View key={k} style={{ flexDirection: 'row', gap: space.sm }}>
                <View style={styles.bullet} />
                <Text selectable style={[type.prose, { flex: 1 }]}>
                  {l.text}
                </Text>
              </View>
            ) : (
              <Text key={k} selectable style={type.prose}>
                {l.text}
              </Text>
            ),
          )}
        </View>
      ))}
      {shown.length < blocks.length ? <MoreButton label="안내 더 보기" onPress={() => setOpen(true)} /> : null}
    </View>
  );
}

function MoreButton({ label, onPress }: { label: string; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" onPress={onPress} style={({ pressed }) => [styles.more, pressed && { opacity: 0.7 }]}>
      <Text style={type.labelStrong}>{label}</Text>
    </Pressable>
  );
}

/** 아래 버튼 곁의 취소 기한 */
export function CancelNote({ closesAt }: { closesAt?: string }) {
  const note = cancelNote(closesAt);
  return note ? <Text style={[type.tinySub, { color: color.sub, textAlign: 'center' }]}>{note}</Text> : null;
}

/** 주최 이름과 계정. 단추는 DM을 보낼 프로필로, 동아리가 연 행사는 동아리로 */
function Host({ name, url, account, clubId }: { name: string; url?: string; account?: string; clubId?: string }) {
  const text = (
    <View style={{ flex: 1, gap: 1 }}>
      <Text style={type.bodyStrong}>{name}</Text>
      {account ? <Text style={[type.caption, { color: color.subStrong }]}>{`@${account}`}</Text> : null}
    </View>
  );
  if (clubId) {
    return (
      <Pressable accessibilityRole="link" onPress={() => router.push(`/clubs/${clubId}`)} style={({ pressed }) => [styles.host, pressed && { opacity: 0.7 }]}>
        {text}
        <Icon name="next" size={18} color={color.faint} />
      </Pressable>
    );
  }
  return (
    <View style={styles.host}>
      {text}
      {url ? (
        <Pressable accessibilityRole="link" accessibilityLabel={`${name} 인스타그램 프로필`} onPress={() => openLink(url)} hitSlop={4} style={({ pressed }) => [styles.profile, pressed && { opacity: 0.7 }]}>
          <Icon name="instagram" size={18} color={color.instagram} />
          <Text style={type.captionStrong}>프로필</Text>
        </Pressable>
      ) : null}
    </View>
  );
}

/** 날짜, 장소(복사), 신청 마감 */
export function KeyInfo({ event: e }: { event: EventDetail }) {
  const when = whenOf(e);
  const place = placeOf(e, REGIONS[e.region]);
  const closing = closingLines(e);
  const seats = seatsOf(e);
  return (
    <View>
      <KeyRow icon="events" name="날짜와 시간" main={when.main} more={when.more} />
      <KeyRow icon="place" name="장소" main={place.main} more={place.more} right={<Copy text={place.copy} />} />
      {closing.length ? (
        <View style={styles.key}>
          <IconTile icon="clock" />
          <View style={{ flex: 1, gap: 3 }}>
            <Text style={[type.caption, { color: color.sub }]}>신청 마감</Text>
            {closing.map((c, i) =>
              c.sub ? (
                <Text key={i} style={[type.caption, { color: color.subStrong }]}>
                  {c.text}
                </Text>
              ) : (
                <View key={i} style={{ flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', columnGap: space.sm, rowGap: 2 }}>
                  <Text style={[type.rowTitle, c.closed && { color: color.hot }]}>{c.text}</Text>
                  {c.left === undefined ? null : (
                    <View style={[styles.left, c.left <= 7 && { backgroundColor: color.hotSoft }]}>
                      <Text style={[type.tiny, { color: c.left <= 7 ? color.hot : color.able }]}>{c.left <= 0 ? '오늘' : `D-${c.left}`}</Text>
                    </View>
                  )}
                </View>
              ),
            )}
          </View>
        </View>
      ) : null}
      {seats ? (
        <Pressable accessibilityRole="button" onPress={() => router.push(`/events/${e.eventId}/applicants`)} style={({ pressed }) => pressed && { opacity: 0.7 }}>
          <KeyRow icon="club" name="신청 현황" main={seats} more="신청 현황" right={<Icon name="next" size={18} color={color.faint} />} />
        </Pressable>
      ) : null}
    </View>
  );
}

function KeyRow({ icon, name, main, more, right }: { icon: IconName; name: string; main: string; more?: string; right?: ReactNode }) {
  return (
    <View style={styles.key}>
      <IconTile icon={icon} />
      <View accessible accessibilityLabel={[name, main, more].filter(Boolean).join(', ')} style={{ flex: 1, gap: 2 }}>
        <Text style={type.rowTitle}>{main}</Text>
        {more ? <Text style={[type.caption, { color: color.subStrong }]}>{more}</Text> : null}
      </View>
      {right}
    </View>
  );
}

/** 누르면 잠깐 체크로 바뀐다 */
function Copy({ text }: { text: string }) {
  const [copied, setCopied] = useState(false);
  useEffect(() => {
    if (!copied) return;
    const timer = setTimeout(() => setCopied(false), 1600);
    return () => clearTimeout(timer);
  }, [copied]);
  const copy = async () => {
    try {
      await Clipboard.setStringAsync(text);
      setCopied(true);
    } catch {
      notify('주소를 복사하지 못했어요', text);
    }
  };
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={copied ? '장소를 복사했어요' : '장소 복사'} accessibilityLiveRegion="polite" onPress={() => void copy()} hitSlop={4} style={({ pressed }) => [styles.copy, pressed && { opacity: 0.7 }]}>
      <Icon name={copied ? 'check' : 'copy'} size={size.iconXs} color={copied ? color.fit : color.sub} />
      <Text style={[type.captionStrong, { color: color.subStrong }]}>복사</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  part: { borderTopWidth: 8, borderTopColor: color.fill, paddingHorizontal: space.explore, paddingVertical: 28 },
  line: { borderTopWidth: 1, borderTopColor: color.line },
  price: { flexDirection: 'row', justifyContent: 'space-between', gap: space.lg, paddingVertical: 14 },
  pair: { flexDirection: 'row', justifyContent: 'space-between', gap: space.lg, paddingVertical: space.sm },
  name: { borderRadius: 7, paddingHorizontal: 9, paddingVertical: space.xs, backgroundColor: color.fill },
  bullet: { width: 3, height: 3, borderRadius: radius.pill, marginTop: 10, marginLeft: 1, backgroundColor: color.sub },
  timeDot: { width: 9, height: 9, marginTop: 6, borderRadius: radius.pill, borderWidth: 2, borderColor: color.control, backgroundColor: color.bg },
  timeLine: { position: 'absolute', top: 15, bottom: -6, width: 1, backgroundColor: color.outline },
  more: { minHeight: size.touch, marginTop: 14, borderRadius: radius.md, backgroundColor: color.fill, alignItems: 'center', justifyContent: 'center' },
  fit: { flexDirection: 'row', gap: 10, padding: space.lg, borderRadius: radius.lg },
  fitDot: { width: 22, height: 22, borderRadius: radius.pill, alignItems: 'center', justifyContent: 'center' },
  edit: { minHeight: 28, justifyContent: 'center', paddingHorizontal: space.md, borderRadius: radius.pill, backgroundColor: color.fill },
  host: { flexDirection: 'row', alignItems: 'center', gap: space.md, paddingVertical: 7 },
  profile: { minHeight: 40, flexDirection: 'row', alignItems: 'center', gap: 6, paddingHorizontal: 14, borderRadius: 10, backgroundColor: color.fill },
  key: { flexDirection: 'row', alignItems: 'center', gap: 14, paddingVertical: 11 },
  left: { borderRadius: 6, paddingHorizontal: 6, paddingVertical: 1, backgroundColor: color.ableSoft },
  copy: { minHeight: 36, flexDirection: 'row', alignItems: 'center', gap: 5, paddingHorizontal: space.md, borderRadius: 10, backgroundColor: color.fill },
});
