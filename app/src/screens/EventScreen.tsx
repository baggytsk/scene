import { Stack, router, useLocalSearchParams } from 'expo-router';
import { useRef, useState, type ReactNode } from 'react';
import { Pressable, ScrollView, StyleSheet, View, useWindowDimensions, type NativeScrollEvent, type NativeSyntheticEvent, type ScrollViewInstance } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { ApiError, messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { contactUs } from '../contact';
import { useMe } from '../auth/session';
import { GENRES } from '../club/codes';
import { useCancelApplication, useEvent, useLikeEvent, useMarkApplied, useScrapEvent, type EventDetail } from '../event/api';
import { isInstagram, manageStatus, openLink } from '../event/codes';
import { countLinkOpen, useCountView } from '../event/count';
import { CLOSED_LABELS, applyStep, applyWord, canMark, cancelQuestion, detailTitle, feeOf, fieldsOf } from '../event/detail';
import { barOf, doneLabel, formatOf, mainKind, marksOf, type Bar } from '../event/display';
import { EventMarks } from '../event/EventMarks';
import { PhotoViewer } from '../PhotoPager';
import { AccountCheck, ApproveBar, ChangeCard, RejectReview } from '../event/ReviewBar';
import { EventSections, KeyInfo, jumpsOf } from '../event/EventSections';
import { APPLIED, cancelNote, closingOf, originOf } from '../event/sections';
import { useAskOnReturn } from '../event/returned';
import { askAfterAction } from '../notification/push';
import { deviceIsNotSeoul } from '../reservation/seoul';
import { ShareSheet } from '../share/ShareSheet';
import { EventPoster, IconTile, PosterButton, PosterNav } from '../ui/blocks';
import { Button, Card, CardSub, Empty, ErrorState, Header, HeaderAction, Icon, IconButton, Loading, Note, Screen, Sheet, SheetMenuRow, Text, afterSheet, confirm, goBackOr, notify, type IconName } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';

/** S-23 행사 상세. 공유 링크(/e/…) · 알림이 여기로 온다. 비로그인도 본다 */
export default function EventScreen() {
  const { eventId } = useLocalSearchParams<{ eventId: string }>();
  const me = useMe();
  const event = useEvent(eventId);
  useCountView(eventId, event.data?.status === 'PUBLISHED' || event.data?.status === 'CANCELED');
  const like = useLikeEvent(eventId);
  const scrap = useScrapEvent();
  const top = useSafeAreaInsets().top;
  const [viewing, setViewing] = useState(false);
  const [rejecting, setRejecting] = useState(false);
  const [broken, setBroken] = useState<string[]>([]);
  const [sharing, setSharing] = useState(false);
  const jump = useJump(top + STICKY, top);
  const toComments = () => router.push(`/events/${eventId}/comments`);

  if (event.isPending) return <Loading />;
  if (!event.data) {
    // 검수 중 · 반려 · 지움을 구분해 알리지 않는다
    const gone = event.error instanceof ApiError && [400, 404].includes(event.error.problem.status);
    return (
      <Screen explore>
        <Header title="행사 상세" onBack={() => goBackOr('/events')} />
        {gone ? (
          <Empty title="볼 수 없는 행사예요" action={<Button label="행사 둘러보기" onPress={() => router.replace('/events')} />}>
            삭제됐거나 주소가 바뀐 행사예요
          </Empty>
        ) : (
          <ErrorState message={messageOf(event.error)} onRetry={() => event.refetch()} />
        )}
      </Screen>
    );
  }

  const e = event.data;
  const review = e.manage?.review;
  const reviewing = !!me.data?.serviceAdmin && review?.status === 'REVIEW';
  const failed = { onError: (error: unknown) => notify('다시 해 주세요', messageOf(error)) };
  const toggleLike = () => (me.data ? like.mutate(!e.likedByMe, failed) : loginThenReturn(`/events/${eventId}`));
  const toggleScrap = () => (me.data ? scrap.mutate({ eventId, on: !e.scrappedByMe }, failed) : loginThenReturn(`/events/${eventId}`));
  // 공개 전에는 받은 사람이 열 수 없다
  const share = e.status === 'PUBLISHED' ? e.shareUrl : undefined;
  const isPublic = e.status === 'PUBLISHED' || e.status === 'CANCELED';
  const over = e.status === 'CANCELED' || Date.parse(e.lastEndsAt) <= Date.now();
  const marks = isPublic ? marksOf(e, e.appliedMark || !!e.apply?.mine) : [];
  // 불러오지 못한 장은 빼고 다음 장을 보인다
  const posters = e.posters.filter((p) => !broken.includes(p.url));
  const poster = reviewing ? undefined : posters[0]?.url;
  const back = () => goBackOr('/events');
  const report = () => (me.data ? router.push({ pathname: '/report', params: { type: 'EVENT', id: eventId } }) : loginThenReturn(`/events/${eventId}`));
  const done = () => goBackOr('/admin/reviews');
  if (rejecting && reviewing && review) {
    return <RejectReview event={e} review={review} onDone={done} onBack={() => setRejecting(false)} />;
  }
  // 모은 행사는 서비스 관리자가 화면에서 바로 고친다
  const admin = !!e.source && !!e.manage?.manageable && !reviewing;
  const edit = admin && !over ? () => router.push(`/events/${eventId}/edit`) : undefined;
  const origin = originOf(e);
  const account = e.source?.details?.account;

  return (
    <Screen explore bare={!!poster} bar footer={reviewing && review ? <ApproveBar event={e} review={review} onDone={done} onReject={() => setRejecting(true)} /> : hasBar(e) ? <ApplyBar event={e} loggedIn={!!me.data} /> : undefined}>
      {/* iOS는 화면 옵션으로만 시계 글자색이 바뀐다 */}
      <Stack.Screen options={{ statusBarStyle: poster && !jump.stuck ? 'light' : 'dark' }} />
      {poster ? null : <Header title={reviewing ? '검수' : detailTitle(e)} onBack={back} right={edit ? <HeaderAction label="수정" onPress={edit} /> : undefined} />}
      {/* 포스터 바탕이 화면 폭을 채우게 스크롤 자리를 넓힌다 */}
      <ScrollView ref={jump.ref} onScroll={jump.onScroll} scrollEventThrottle={32} showsVerticalScrollIndicator={false} style={{ marginHorizontal: -space.explore }}>
        {poster ? <EventPoster key={poster} top={top} photo={poster} count={posters.length} onPhoto={() => setViewing(true)} onFail={() => setBroken((urls) => [...urls, poster])} /> : null}
        <View onLayout={(l) => jump.onHead(l.nativeEvent.layout.y)} style={[styles.head, !!poster && styles.headOver]}>
          {!reviewing && e.manage && !isPublic ? <Notice title={manageStatus(e.status, review)} sub={review?.status === 'REJECTED' && review.rejectReason ? `사유: ${review.rejectReason}` : undefined} /> : null}
          {e.manage && review?.kind === 'CHANGE' && review.status === 'REVIEW' ? <ChangeCard title="검수 중인 수정 내용" before={fieldsOf(e)} after={e.manage.form} /> : null}
          <View style={{ gap: space.xs }}>
            <Text style={[type.labelStrong, { lineHeight: 20, color: color.sub }]}>{formatOf(e, e.genres.map((g) => GENRES[g]))}</Text>
            <Text accessibilityRole="header" style={type.eventTitle}>
              {e.title}
            </Text>
            <EventMarks marks={marks} style={{ paddingTop: space.sm }} />
          </View>
          {isPublic && !reviewing ? (
            <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.sm }}>
              {e.status === 'PUBLISHED' ? <ActionTile icon="heart" label={counted('좋아요', e.likeCount)} on={e.likedByMe} onPress={toggleLike} /> : null}
              <ActionTile icon="comment" label={counted('댓글', e.commentCount)} onPress={toComments} />
              {share ? <ActionTile icon="share" label="공유" onPress={() => setSharing(true)} /> : null}
              {/* 취소된 행사는 스크랩을 빼기만 할 수 있다 */}
              {e.status === 'PUBLISHED' || e.scrappedByMe ? <ActionTile icon="scrap" label="스크랩" on={e.scrappedByMe} onPress={toggleScrap} /> : null}
            </View>
          ) : null}
          <KeyInfo event={e} />
          {reviewing && e.paid && e.manage?.form.applyMethod === 'IN_APP' ? <AccountCheck eventId={eventId} /> : null}
        </View>
        <View onLayout={(l) => jump.onBody(l.nativeEvent.layout.y)}>
          <EventSections event={e} position={isPublic && !reviewing} over={over} onPlace={jump.onPlace} />
        </View>
        {isPublic && !reviewing ? (
          <View style={styles.foot}>
            {canMark(e) ? <AppliedMark event={e} loggedIn={!!me.data} /> : null}
            <View style={styles.links}>
              {e.source ? <FootRow icon="instagram" tone="instagram" title="포스터 출처" sub={account ? `@${account}` : (e.host.nickname ?? '주최자 게시물')} onPress={() => openLink(account ? `https://www.instagram.com/${account}/` : origin)} /> : null}
              {e.source ? <FootRow icon="edit" title="주최자이신가요?" sub="수정이나 내림 요청하기" onPress={() => contactUs(`SCENE 행사 수정 요청: ${e.title}`)} /> : null}
              {admin ? <FootRow icon="settings" tone="ink" title="행사 관리하기" sub="취소와 삭제도 여기에서 해요" onPress={() => router.push(`/events/${eventId}/manage`)} /> : !e.manage ? <FootRow icon="report" title="신고하기" onPress={report} /> : null}
            </View>
            {deviceIsNotSeoul() ? <Note>시각은 모두 서울 시각이에요.</Note> : null}
          </View>
        ) : null}
      </ScrollView>
      {poster && !jump.stuck ? (
        <PosterNav top={top} onBack={back}>
          {origin ? <PosterButton link icon="instagram" label={isInstagram(origin) ? '인스타 원본' : '원본 공지'} onPress={() => openLink(origin)} /> : null}
          {edit ? <PosterButton white icon="edit" label="수정" onPress={edit} /> : null}
        </PosterNav>
      ) : null}
      {poster && jump.stuck ? <StickyHead top={top} title={e.title} tabs={jumpsOf(e, over)} now={jump.now} onTab={jump.to} onBack={back} onShare={share ? () => setSharing(true) : undefined} /> : null}
      {sharing && share ? <ShareSheet title={e.title} url={share} onClose={() => setSharing(false)} /> : null}
      {viewing ? <PhotoViewer photos={posters} label={`${e.title} 포스터`} onClose={() => setViewing(false)} /> : null}
    </Screen>
  );
}

/** 0이면 숫자를 숨긴다 */
const counted = (name: string, count: number) => (count ? `${name} ${count}` : name);

/** 위에 붙는 줄의 높이 (바로 가기까지) */
const STICKY = 96;

/** 화면을 내리면 위에 붙는 줄과, 누른 덩어리로 가기 */
function useJump(offset: number, top: number) {
  const ref = useRef<ScrollViewInstance>(null);
  const head = useRef(0);
  const body = useRef(0);
  const places = useRef(new Map<string, number>());
  const [stuck, setStuck] = useState(false);
  const [now, setNow] = useState<string>();
  return {
    ref,
    stuck,
    now,
    onHead: (y: number) => void (head.current = y),
    onBody: (y: number) => void (body.current = y),
    onPlace: (title: string, y: number) => void places.current.set(title, y),
    onScroll: (s: NativeSyntheticEvent<NativeScrollEvent>) => {
      const { contentOffset, contentSize, layoutMeasurement } = s.nativeEvent;
      const y = contentOffset.y;
      // 흰 시트가 포스터 위의 버튼에 닿으면 머리글로 바꾼다 (버튼이 제목을 가리지 않게)
      setStuck(y > head.current - top - size.touch);
      const at = y + offset + 8 - body.current;
      const passed = [...places.current].filter(([, top]) => top <= at).sort((a, b) => b[1] - a[1])[0];
      const last = [...places.current].sort((a, b) => b[1] - a[1])[0];
      setNow(y + layoutMeasurement.height >= contentSize.height - 4 ? last?.[0] : passed?.[0]);
    },
    to: (title: string) => {
      const y = places.current.get(title);
      if (y !== undefined) ref.current?.scrollTo({ y: body.current + y - offset + 8, animated: true });
    },
  };
}

function StickyHead({ top, title, tabs, now, onTab, onBack, onShare }: { top: number; title: string; tabs: string[]; now?: string; onTab: (title: string) => void; onBack: () => void; onShare?: () => void }) {
  return (
    <View style={[styles.sticky, { paddingTop: top }]}>
      <View style={{ flexDirection: 'row', alignItems: 'center', paddingHorizontal: space.sm }}>
        <IconButton icon="back" name="뒤로" onPress={onBack} />
        <Text style={[type.rowTitle, { flex: 1 }]} numberOfLines={1}>
          {title}
        </Text>
        {onShare ? <IconButton icon="share" name="공유" onPress={onShare} /> : <View style={{ width: size.touch, height: size.touch }} />}
      </View>
      {tabs.length > 1 ? (
        <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ gap: space.xl, paddingHorizontal: space.explore }}>
          {tabs.map((t) => (
            <Pressable key={t} accessibilityRole="tab" accessibilityState={{ selected: t === now }} onPress={() => onTab(t)} style={[styles.tab, t === now && { borderBottomColor: color.text }]}>
              <Text style={[type.labelStrong, t !== now && { color: color.sub }]}>{t}</Text>
            </Pressable>
          ))}
        </ScrollView>
      ) : null}
    </View>
  );
}

/** 좋아요 · 댓글 · 공유 · 스크랩 */
function ActionTile({ icon, label, on, onPress }: { icon: 'heart' | 'comment' | 'share' | 'scrap'; label: string; on?: boolean; onPress: () => void }) {
  const tint = !on ? undefined : icon === 'heart' ? { icon: color.like, text: color.hot } : { icon: color.on, text: color.able };
  return (
    <Pressable accessibilityRole="button" accessibilityState={{ selected: !!on }} onPress={onPress} style={({ pressed }) => [styles.action, pressed && { opacity: 0.7 }]}>
      <Icon name={on && icon === 'heart' ? 'heartOn' : on && icon === 'scrap' ? 'scrapOn' : icon} size={size.iconMd} color={tint?.icon ?? color.subStrong} />
      <Text style={[type.tiny, { color: tint?.text ?? color.text }]}>{label}</Text>
    </Pressable>
  );
}

/** 맨 아래 묶음의 한 줄 */
function FootRow({ icon, tone = 'white', title, sub, onPress }: { icon: IconName; tone?: 'white' | 'instagram' | 'ink'; title: string; sub?: string; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" onPress={onPress} style={({ pressed }) => [styles.footRow, pressed && { opacity: 0.7 }]}>
      <IconTile small icon={icon} tone={tone} />
      <View style={{ flex: 1, gap: 1 }}>
        <Text style={type.bodyStrong}>{title}</Text>
        {sub ? <Text style={[type.caption, { color: color.subStrong }]}>{sub}</Text> : null}
      </View>
      <Icon name="next" size={18} color={color.faint} />
    </Pressable>
  );
}

/** '신청했어요'를 켜고 끈다. 켜고 나면 알림을 켤지 한 번 묻는다. 시트에서 켰으면 닫힌 다음에 */
function useMark(eventId: string) {
  const mark = useMarkApplied(eventId);
  return (on: boolean) =>
    mark.mutate(on, {
      onSuccess: () => on && afterSheet(() => void askAfterAction()),
      onError: (error) => afterSheet(() => notify('다시 해 주세요', messageOf(error))),
    });
}

/** 앱 밖에서 신청한 행사에 직접 남기는 표시 */
function AppliedMark({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const mark = useMark(e.eventId);
  const on = !!e.appliedMark;
  const word = applyWord(e);
  return (
    <Pressable accessibilityRole="switch" accessibilityLabel={`${word} 여부`} accessibilityState={{ checked: on }} onPress={() => (loggedIn ? mark(!on) : loginThenReturn(`/events/${e.eventId}`))} style={styles.mark}>
      <View style={{ flex: 1, gap: 2 }}>
        <Text style={type.bodyStrong}>{`${word} 여부`}</Text>
        <Text style={[type.caption, { color: color.subStrong }]}>{on ? doneLabel(e) : `${word}했다면 확인을 위해 표시해 주세요.`}</Text>
      </View>
      <View style={[styles.track, on && { backgroundColor: color.on, alignItems: 'flex-end' }]}>
        <View style={styles.knob} />
      </View>
    </Pressable>
  );
}

function Notice({ title, sub }: { title: string; sub?: string }) {
  return (
    <Card>
      <Text style={type.bodyStrong}>{title}</Text>
      {sub ? <CardSub>{sub}</CardSub> : null}
    </Card>
  );
}

/** 아래에 버튼이 있나 */
const hasBar = (e: EventDetail) => (!!e.manage?.manageable && !e.source) || !!barOf(e) || (e.applyMethod === 'IN_APP' && applyStep(e) !== 'NONE');

/** 아래 바의 상태 글이 커지는 한도. 더 커지면 작은 화면에서 본문이 가려진다 */
const BAR_SCALE = 1.6;

/** 아래 바: 왼쪽은 상태, 오른쪽은 버튼 */
function BarRow({ title, note, children }: { title: string; note?: string; children: ReactNode }) {
  // 글씨를 크게 쓰면 나란히 놓을 자리가 없어 위아래로 쌓는다
  const stacked = useWindowDimensions().fontScale > 1.3;
  return (
    <View style={{ flexDirection: stacked ? 'column' : 'row', alignItems: stacked ? 'stretch' : 'center', gap: space.md }}>
      <View style={{ flex: stacked ? undefined : 1, gap: 1 }}>
        {/* 상태가 둘이면 쉼표에서만 줄을 바꾼다 */}
        <View accessible accessibilityLabel={title} style={{ flexDirection: 'row', flexWrap: 'wrap', columnGap: space.xs }}>
          {title.split(/(?<=,) /).map((t) => (
            <Text key={t} maxFontSizeMultiplier={BAR_SCALE} style={type.bodyStrong}>
              {t}
            </Text>
          ))}
        </View>
        {note ? <Text maxFontSizeMultiplier={BAR_SCALE} style={[type.tinySub, { color: color.subStrong }]}>{note}</Text> : null}
      </View>
      {children}
    </View>
  );
}

/** 아래 버튼. 내가 연 행사는 관리가 먼저고, 신청도 할 수 있다. 모은 행사는 관리자도 회원과 같은 버튼을 본다 */
function ApplyBar({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const step = applyStep(e);
  if (e.manage?.manageable && !e.source) {
    const canApply = step === 'MINE' || step === 'OPEN';
    return (
      <>
        {canApply ? e.apply?.mine ? <InAppApply event={e} loggedIn /> : <Button variant="plain" label="나도 신청하기" onPress={() => router.push(`/events/${e.eventId}/apply`)} /> : null}
        <Button bar label="행사 관리하기" onPress={() => router.push(`/events/${e.eventId}/manage`)} />
      </>
    );
  }
  const shown = barOf(e);
  if (shown) return <OutsideApply event={e} shown={shown} loggedIn={loggedIn} />;
  return <InAppApply event={e} loggedIn={loggedIn} />;
}

/** S-23G 앱 밖에서 신청하는 행사와, 신청할 수 없게 된 행사. 신청할 곳이 여럿이면(종목마다 폼이 다름) 고르게 한다 */
function OutsideApply({ event: e, shown, loggedIn }: { event: EventDetail; shown: Bar; loggedIn: boolean }) {
  const [picking, setPicking] = useState(false);
  const [asking, setAsking] = useState(false);
  const mark = useMark(e.eventId);
  const askLater = useAskOnReturn(e.eventId, () => setAsking(true));
  const word = applyWord(e);
  const leave = (url: string) => {
    countLinkOpen(e.eventId);
    if (loggedIn && canMark(e) && !e.appliedMark) askLater();
    openLink(url);
  };
  const press = () => {
    const { go } = shown;
    if (go.to === 'others') router.navigate(`/events?tab=${mainKind(e) === 'CLASS' ? 'class' : 'event'}&kinds=${mainKind(e)}&genres=&areas=`);
    else if (go.to === 'pick') setPicking(true);
    else if (go.apply) leave(go.url);
    else openLink(go.url);
  };
  return (
    <>
      <BarRow title={shown.title} note={shown.note}>
        <Button bar variant={shown.quiet || shown.go.to === 'others' ? 'secondary' : 'primary'} icon={shown.label.startsWith('피드') ? 'instagram' : undefined} label={shown.label} onPress={press} />
      </BarRow>
      {picking && shown.go.to === 'pick' ? (
        <Sheet title={`어디에 ${word}할까요?`} onClose={() => setPicking(false)}>
          <View>
            {shown.go.ways.map((w) => (
              <SheetMenuRow
                key={`${w.label}${w.url}`}
                label={w.label}
                value={w.via}
                icon="external"
                onPress={() => {
                  setPicking(false);
                  afterSheet(() => leave(w.url));
                }}
              />
            ))}
            <SheetMenuRow last label="닫기" onPress={() => setPicking(false)} />
          </View>
        </Sheet>
      ) : null}
      {asking ? (
        <Sheet title={`${word === '예매' ? '예매를' : '신청을'} 마쳤나요?`} message="표시한 내용은 공유되지 않습니다." onClose={() => setAsking(false)}>
          <Pair
            no="아직 아니에요"
            onNo={() => setAsking(false)}
            yes="표시하기"
            onYes={() => {
              setAsking(false);
              mark(true);
            }}
          />
        </Sheet>
      ) : null}
    </>
  );
}

/** 시트 아래 나란한 두 버튼 */
function Pair({ no, onNo, yes, onYes }: { no: string; onNo: () => void; yes: string; onYes: () => void }) {
  return (
    <View style={{ flexDirection: 'row', gap: space.sm }}>
      <View style={{ flex: 1 }}>
        <Button bar variant="secondary" label={no} onPress={onNo} />
      </View>
      <View style={{ flex: 1 }}>
        <Button bar label={yes} onPress={onYes} />
      </View>
    </View>
  );
}

/** 앱 안 신청: 신청하기 · 신청함(취소) · 받지 않는 까닭 */
function InAppApply({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const cancel = useCancelApplication(e.eventId);
  const apply = e.apply;
  if (!apply) return null;
  const mine = apply.mine && apply.tickets.find((t) => t.ticketId === apply.mine?.ticketId);
  if (apply.mine) {
    const paid = !!mine && mine.price > 0;
    const doCancel = async () => {
      if (!(await confirm(...cancelQuestion(paid)))) return;
      try {
        await cancel.mutateAsync();
        notify('신청을 취소했어요', paid ? '주최자에게 취소했다고 알렸어요.' : undefined);
      } catch (error) {
        notify('취소하지 못했어요', messageOf(error));
      }
    };
    const closed = !!apply.closesAt && Date.parse(apply.closesAt) <= Date.now();
    const note = [mine?.name, closed ? '마감이 지나 앱에서 취소할 수 없어요' : cancelNote(apply.closesAt)].filter(Boolean).join(', ');
    return (
      <BarRow title={APPLIED.label} note={note}>
        {closed ? null : <Button bar variant="secondary" label="신청 취소하기" onPress={doCancel} busy={cancel.isPending} />}
      </BarRow>
    );
  }
  if (apply.state !== 'OPEN') return <Button bar label={CLOSED_LABELS[apply.state]} onPress={() => undefined} disabled />;
  return (
    <BarRow title={closingOf(e)?.main ?? '신청할 수 있어요'} note={feeOf(e)}>
      <Button
        bar
        label={loggedIn ? '신청하기' : '로그인하고 신청하기'}
        onPress={() => (loggedIn ? router.push(`/events/${e.eventId}/apply`) : loginThenReturn(`/events/${e.eventId}`))}
      />
    </BarRow>
  );
}

const styles = StyleSheet.create({
  head: { gap: space.lg, paddingHorizontal: space.explore, paddingBottom: space.md },
  // 포스터 바탕 위로 둥글게 겹친다
  headOver: { marginTop: -24, paddingTop: 28, borderTopLeftRadius: 24, borderTopRightRadius: 24, backgroundColor: color.bg },
  action: { flexGrow: 1, flexBasis: 68, minHeight: 60, paddingVertical: space.sm, alignItems: 'center', justifyContent: 'center', gap: space.xs, borderRadius: 14, backgroundColor: color.surface },
  foot: { borderTopWidth: 8, borderTopColor: color.fill, paddingHorizontal: space.explore, paddingTop: 20, paddingBottom: 24, gap: space.md },
  links: { borderRadius: radius.lg, backgroundColor: color.surface, paddingHorizontal: space.lg, paddingVertical: space.xs },
  footRow: { flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 64, paddingVertical: 10 },
  sticky: { position: 'absolute', top: 0, left: 0, right: 0, backgroundColor: color.bg, borderBottomWidth: 1, borderBottomColor: color.line },
  tab: { minHeight: size.touch, justifyContent: 'center', borderBottomWidth: 2, borderBottomColor: 'transparent' },
  mark: { flexDirection: 'row', alignItems: 'center', gap: space.md, padding: space.lg, borderRadius: radius.lg, backgroundColor: color.surface },
  track: { width: 48, height: 28, borderRadius: radius.pill, backgroundColor: color.outline, padding: 3, alignItems: 'flex-start' },
  knob: { width: 22, height: 22, borderRadius: radius.pill, backgroundColor: color.bg },
});
