import * as Clipboard from 'expo-clipboard';
import { router } from 'expo-router';
import { useEffect, useState, type ReactNode } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import { REGIONS } from '../club/codes';
import { useMe } from '../auth/session';
import { positionLabel } from '../position';
import { Icon, Text, notify, type IconName } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';
import type { EventDetail } from './api';
import { isClass, openLink } from './codes';
import { applyWord } from './detail';
import { areaOf, blocksOf, cancelNote, closingOf, contactOf, feeNote, hostsOf, lineupOf, originOf, pricesOf, seatsOf, viewingNote, type Block } from './sections';
import { detailWhen } from './when';

/** 행사 상세의 본문 (앱). 비어 있는 묶음은 그리지 않는다. 웹은 web/EventSections.tsx */
export function EventSections({ event: e, position, poster }: { event: EventDetail; /** 참가 자격 아래에 내 포지션을 보인다 */ position?: boolean; /** 위에 포스터가 보이나 */ poster: boolean }) {
  const prices = pricesOf(e);
  const lineup = lineupOf(e.lineup);
  const viewing = [feeNote(e), viewingNote(e)].filter(Boolean).join(' ');
  const contact = contactOf(e);
  const eligibility = blocksOf(e.eligibility);
  // 포스터가 보이면 그 위의 '원본 공지'로 간다
  const origin = e.source?.url && poster ? undefined : originOf(e);
  return (
    <>
      <Blocks title="참가 자격" blocks={eligibility} />
      {position && eligibility.length ? <MyPosition /> : null}
      {prices.length ? (
        <Part title={isClass(e.kinds) ? '수강료' : '가격'} boxed>
          {prices.map((g, i) => (
            <View key={`${g.title}${i}`} style={[styles.group, i > 0 && styles.line]}>
              {g.title ? <Text style={type.labelStrong}>{g.title}</Text> : null}
              {g.lines.map((l, n) => (
                <View key={n} style={styles.priceLine}>
                  <Text style={[g.title ? type.label : type.labelStrong, { flex: 1 }, !!g.title && { color: color.subStrong }]}>{l.label}</Text>
                  <Text style={[type.labelStrong, { maxWidth: '60%', textAlign: 'right' }]}>{l.amount}</Text>
                </View>
              ))}
            </View>
          ))}
          {viewing ? <Text style={[type.note, styles.line, { color: color.subStrong, paddingVertical: 14 }]}>{viewing}</Text> : null}
        </Part>
      ) : null}
      {lineup.length ? (
        <Part title={isClass(e.kinds) ? '강사' : '라인업'}>
          {lineup.map((c, i) => (
            <View key={i} style={[styles.row, i > 0 && styles.line]}>
              {c.label ? <Text style={[type.labelStrong, { color: color.subStrong, flexShrink: 0, maxWidth: '45%' }]}>{c.label}</Text> : null}
              <View style={{ flex: 1, gap: 2 }}>
                {c.names.map((n, k) => (
                  <Text key={k} style={[type.labelStrong, c.label ? { textAlign: 'right' } : null]}>
                    {n.name}
                    {n.team ? <Text style={[type.caption, { color: color.subStrong }]}>{` (${n.team})`}</Text> : null}
                  </Text>
                ))}
              </View>
            </View>
          ))}
        </Part>
      ) : null}
      <Blocks title={isClass(e.kinds) ? '수업 소개' : e.source ? '사이드와 룰' : '행사 소개'} blocks={blocksOf(e.description)} />
      <Blocks title="안내" blocks={blocksOf(e.notes, true)} flat />
      <Part title="주최와 문의" boxed>
        {hostsOf(e).map((h, i) => (
          <Host key={i} {...h} line={i > 0} />
        ))}
        {contact ? (
          <Text selectable style={[type.note, styles.line, { color: color.subStrong, paddingVertical: 14 }]}>
            {`문의: ${contact}`}
          </Text>
        ) : null}
        {hostsOf(e).some((h) => h.account) ? <Text style={[type.note, styles.line, { color: color.subStrong, paddingVertical: 14 }]}>DM은 인스타그램 프로필에서 보낼 수 있어요.</Text> : null}
      </Part>
      {origin ? (
        <Pressable accessibilityRole="link" onPress={() => openLink(origin)} style={({ pressed }) => [styles.origin, pressed && { opacity: 0.7 }]}>
          <Text style={type.labelStrong}>{e.source ? '원본 공지 보기' : '인스타그램에서 보기'}</Text>
          <Icon name="next" size={size.iconXs} color={color.sub} />
        </Pressable>
      ) : null}
    </>
  );
}

/** 자격과 견줘 볼 내 포지션. 나만 본다. 로그인 전이거나 앞 서버면 없다 */
function MyPosition() {
  const position = useMe().data?.position;
  if (!position) return null;
  const mine = positionLabel(position);
  const edit = () => router.push('/me/position');
  return (
    <View style={styles.position}>
      <View style={{ flex: 1, gap: 3 }}>
        <Text style={[type.tiny, { color: color.sub }]}>내 포지션</Text>
        <Text style={type.bodyStrong}>{mine ?? '아직 적지 않았어요'}</Text>
      </View>
      <Pressable accessibilityRole="button" accessibilityLabel={mine ? '내 포지션 수정' : '내 포지션 추가'} onPress={edit} hitSlop={6} style={({ pressed }) => [styles.edit, pressed && { opacity: 0.7 }]}>
        <Text style={type.captionStrong}>{mine ? '수정' : '추가'}</Text>
      </Pressable>
    </View>
  );
}

/** 아래 버튼 곁의 취소 기한 */
export function CancelNote({ closesAt }: { closesAt?: string }) {
  const note = cancelNote(closesAt);
  return note ? <Text style={[type.tinySub, { color: color.sub, textAlign: 'center' }]}>{note}</Text> : null;
}

/** 주최 이름과 계정. 이름을 누르면 인스타 프로필이나 동아리로, 단추는 DM을 보낼 프로필로 */
function Host({ name, url, account, clubId, line }: { name: string; url?: string; account?: string; clubId?: string; line: boolean }) {
  const open = url ? () => openLink(url) : clubId ? () => router.push(`/clubs/${clubId}`) : undefined;
  return (
    <View style={[styles.host, line && styles.line]}>
      <Pressable accessibilityRole={open ? 'link' : undefined} accessibilityHint={url ? '인스타그램 프로필 열기' : undefined} disabled={!open} onPress={open} style={{ flex: 1, gap: 2 }}>
        <Text style={type.bodyStrong}>{name}</Text>
        {account ? <Text style={[type.caption, { color: color.subStrong }]}>{`@${account}`}</Text> : null}
      </Pressable>
      {account ? (
        <Pressable accessibilityRole="link" accessibilityLabel={`${name} 인스타 프로필`} onPress={() => openLink(url)} hitSlop={4} style={({ pressed }) => [styles.dm, pressed && { opacity: 0.7 }]}>
          <Text style={[type.captionStrong, { color: color.onPrimary }]}>인스타 프로필</Text>
          <Icon name="external" size={14} color={color.onPrimary} />
        </Pressable>
      ) : clubId ? (
        <Icon name="next" size={size.iconXs} color={color.sub} />
      ) : null}
    </View>
  );
}

/** 핵심 상자: 일시, 장소(주소 복사), 신청 마감 */
export function KeyBox({ event: e }: { event: EventDetail }) {
  const [copied, setCopied] = useState(false);
  useEffect(() => {
    if (!copied) return;
    const timer = setTimeout(() => setCopied(false), 1600);
    return () => clearTimeout(timer);
  }, [copied]);
  const copy = async () => {
    try {
      await Clipboard.setStringAsync(e.address);
      setCopied(true);
    } catch {
      notify('주소를 복사하지 못했어요', e.address);
    }
  };
  const closing = closingOf(e);
  const seats = seatsOf(e);
  return (
    <View style={styles.key}>
      <KeyRow icon="events" label="날짜와 시간" value={detailWhen(e)} />
      <KeyRow
        icon="place"
        label="장소"
        value={`${areaOf(e, REGIONS[e.region])}, ${e.placeName}`}
        more={e.address}
        right={
          <Pressable accessibilityRole="button" accessibilityLabel={copied ? '주소를 복사했어요' : '주소 복사'} accessibilityLiveRegion="polite" onPress={() => void copy()} style={({ pressed }) => [styles.copy, pressed && { opacity: 0.7 }]}>
            <Icon name={copied ? 'check' : 'copy'} size={18} color={copied ? color.text : color.sub} />
          </Pressable>
        }
      />
      {closing ? <KeyRow icon="clock" label={`${applyWord(e)} 마감`} value={closing.main} more={closing.more.join(', ')} /> : null}
      {seats ? <KeyRow icon="club" label="신청 현황" value={seats} onPress={() => router.push(`/events/${e.eventId}/applicants`)} right={<Icon name="next" size={size.iconXs} color={color.sub} />} /> : null}
    </View>
  );
}

function KeyRow({ icon, label, value, more, right, onPress }: { icon: IconName; label: string; value: string; more?: string; right?: ReactNode; onPress?: () => void }) {
  return (
    <Pressable accessibilityRole={onPress ? 'button' : undefined} disabled={!onPress} onPress={onPress} style={({ pressed }) => [styles.keyRow, label !== '날짜와 시간' && styles.line, pressed && { opacity: 0.7 }]}>
      <Icon name={icon} size={size.iconSm} color={color.subStrong} />
      <View style={{ flex: 1, gap: 3 }}>
        <Text style={[type.tiny, { color: color.sub }]}>{label}</Text>
        <Text style={[type.bodyStrong, { lineHeight: 22 }]}>{value}</Text>
        {more ? <Text style={[type.caption, { color: color.subStrong }]}>{more}</Text> : null}
      </View>
      {right}
    </Pressable>
  );
}

/** boxed면 묶음 전체가 회색 상자 하나 */
function Part({ title, boxed, children }: { title: string; boxed?: boolean; children: ReactNode }) {
  return (
    <View style={{ gap: space.sm, paddingTop: space.lg }}>
      <Text accessibilityRole="header" style={type.section}>
        {title}
      </Text>
      <View style={boxed && styles.box}>{children}</View>
    </View>
  );
}

/** 머리글이 있는 글은 묶음 상자로, flat이면 줄로 나눠서, 머리글이 없는 글은 문단으로 */
function Blocks({ title, blocks, flat }: { title: string; blocks: Block[]; flat?: boolean }) {
  if (!blocks.length) return null;
  const plain = blocks.length === 1 && !blocks[0].title;
  return (
    <Part title={title}>
      {blocks.map((b, i) => (
        <View key={i} style={plain ? null : flat ? [styles.group, i > 0 && styles.line] : [styles.block, i > 0 && { marginTop: 10 }]}>
          {b.title && b.title !== title ? <Text style={type.bodyStrong}>{b.title}</Text> : null}
          {b.items.map((item, k) =>
            plain || flat ? (
              <Text key={k} selectable style={type.prose}>
                {item}
              </Text>
            ) : (
              <View key={k} style={{ flexDirection: 'row', gap: 10 }}>
                <View style={styles.bullet} />
                <Text selectable style={[type.prose, { flex: 1 }]}>
                  {item}
                </Text>
              </View>
            ),
          )}
          {b.rows.map((r, k) => (
            <View key={k} style={[styles.priceLine, { paddingVertical: 6 }]}>
              <Text style={[type.labelStrong, { color: color.subStrong }]}>{r.label}</Text>
              <Text style={[type.labelStrong, { flex: 1, textAlign: 'right' }]}>{r.value}</Text>
            </View>
          ))}
        </View>
      ))}
    </Part>
  );
}

const styles = StyleSheet.create({
  key: { backgroundColor: color.surface, borderRadius: radius.lg, paddingHorizontal: 18, paddingVertical: space.xs },
  keyRow: { flexDirection: 'row', alignItems: 'flex-start', gap: 14, paddingVertical: 15 },
  line: { borderTopWidth: 1, borderTopColor: color.lineStrong },
  group: { paddingVertical: 14, gap: 6 },
  priceLine: { flexDirection: 'row', alignItems: 'baseline', justifyContent: 'space-between', gap: space.lg },
  row: { flexDirection: 'row', justifyContent: 'space-between', gap: space.lg, paddingVertical: 11 },
  block: { backgroundColor: color.surface, borderRadius: radius.lg, padding: 18, gap: 7 },
  bullet: { width: 4, height: 4, borderRadius: radius.pill, marginTop: 9, backgroundColor: color.sub },
  box: { backgroundColor: color.surface, borderRadius: radius.lg, paddingHorizontal: 18, paddingVertical: space.xs },
  host: { flexDirection: 'row', alignItems: 'center', gap: space.md, paddingVertical: 14 },
  position: { flexDirection: 'row', alignItems: 'center', gap: space.md, paddingLeft: 18, paddingRight: 14, paddingVertical: space.md, borderRadius: radius.lg, backgroundColor: color.surface },
  edit: { minHeight: 36, justifyContent: 'center', paddingHorizontal: space.md, borderWidth: 1, borderColor: color.outline, borderRadius: radius.pill, backgroundColor: color.bg },
  copy: { width: size.touch, height: size.touch, marginTop: -10, marginRight: -12, alignItems: 'center', justifyContent: 'center' },
  dm: { minHeight: 40, flexDirection: 'row', alignItems: 'center', gap: space.xs, paddingHorizontal: 14, borderRadius: 12, backgroundColor: color.primary },
  origin: { minHeight: 54, marginTop: space.lg, paddingHorizontal: 18, borderWidth: 1, borderColor: color.lineStrong, borderRadius: radius.lg, flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
});
