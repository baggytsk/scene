import { router, useLocalSearchParams } from 'expo-router';
import { useState, type ReactNode } from 'react';
import { ScrollView, StyleSheet, View, useWindowDimensions } from 'react-native';
import { ApiError, messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { contactUs } from '../contact';
import { useMe } from '../auth/session';
import { GENRES } from '../club/codes';
import { useCancelApplication, useEvent, useLikeEvent, useMarkApplied, useScrapEvent, type EventDetail } from '../event/api';
import { isClass, isInstagram, kindsLabel, manageStatus, openLink } from '../event/codes';
import { countLinkOpen, useCountView } from '../event/count';
import { CLOSED_LABELS, MARK, applyStep, applyWord, badgeOf, canMark, cancelQuestion, detailTitle, ended, feeOf, fieldsOf, noteLines, oneDayOpen } from '../event/detail';
import { PhotoViewer } from '../PhotoPager';
import { AccountCheck, ApproveBar, ChangeCard, RejectReview } from '../event/ReviewBar';
import { EventSections, KeyBox } from '../event/EventSections';
import { APPLIED, applyLinks, applyTarget, cancelNote, closingOf, leaveNote, whereApplied, type ApplyTarget } from '../event/sections';
import { useAskOnReturn } from '../event/returned';
import { askAfterAction } from '../notification/push';
import { ShareSheet } from '../share/ShareSheet';
import { CountAction, EventPoster, FloatingBack } from '../ui/blocks';
import { Badge, Button, Card, CardSub, Empty, ErrorState, Header, InfoRow, Loading, Note, Screen, Sheet, SheetMenuRow, SwitchRow, Text, afterSheet, confirm, goBackOr, notify } from '../ui/kit';
import { color, radius, space, type } from '../ui/tokens';

/** S-23 행사 상세. 공유 링크(/e/…) · 알림이 여기로 온다. 비로그인도 본다 */
export default function EventScreen() {
  const { eventId } = useLocalSearchParams<{ eventId: string }>();
  const me = useMe();
  const event = useEvent(eventId);
  useCountView(eventId, event.data?.status === 'PUBLISHED' || event.data?.status === 'CANCELED');
  const like = useLikeEvent(eventId);
  const scrap = useScrapEvent();
  const [viewing, setViewing] = useState(false);
  const [rejecting, setRejecting] = useState(false);
  const [broken, setBroken] = useState<string[]>([]);
  const [sharing, setSharing] = useState(false);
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
  const badge = badgeOf(e);
  const badges = [
    badge ? { label: badge, tone: 'soft' as const } : undefined,
    e.appliedMark || e.apply?.mine ? APPLIED : undefined,
    oneDayOpen(e) ? { label: '원데이 신청 가능', tone: 'soft' as const } : undefined,
  ].filter((b) => b !== undefined);
  // 불러오지 못한 장은 빼고 다음 장을 보인다
  const posters = e.posters.filter((p) => !broken.includes(p.url));
  const poster = posters[0]?.url;
  const back = () => goBackOr('/events');
  const report = () => (me.data ? router.push({ pathname: '/report', params: { type: 'EVENT', id: eventId } }) : loginThenReturn(`/events/${eventId}`));
  const done = () => goBackOr('/admin/reviews');
  if (rejecting && reviewing && review) {
    return <RejectReview event={e} review={review} onDone={done} onBack={() => setRejecting(false)} />;
  }

  return (
    <Screen explore bar footer={reviewing && review ? <ApproveBar event={e} review={review} onDone={done} onReject={() => setRejecting(true)} /> : hasBar(e) ? <ApplyBar event={e} loggedIn={!!me.data} /> : undefined}>
      {reviewing || !poster ? <Header title={reviewing ? '검수' : detailTitle(e)} onBack={back} /> : null}
      {/* 포스터 바탕이 화면 폭을 채우게 스크롤 자리를 넓힌다 */}
      <ScrollView showsVerticalScrollIndicator={false} style={{ marginHorizontal: -space.explore }} contentContainerStyle={{ gap: space.lg, paddingHorizontal: space.explore, paddingBottom: space.xxl }}>
        {poster ? (
          <EventPoster
            key={poster}
            photo={poster}
            count={posters.length}
            credit={e.source ? `포스터 출처 ${e.source.details?.account ? `@${e.source.details.account}` : (e.host.nickname ?? '주최자 게시물')}` : undefined}
            onOrigin={e.source?.url ? () => openLink(e.source?.url) : undefined}
            onPhoto={() => setViewing(true)}
            onFail={() => setBroken((urls) => [...urls, poster])}
          />
        ) : null}
        {!reviewing && e.manage && !isPublic ? (
          <Notice title={manageStatus(e.status, review)} sub={review?.status === 'REJECTED' && review.rejectReason ? `사유: ${review.rejectReason}` : undefined} />
        ) : null}
        {e.manage && review?.kind === 'CHANGE' && review.status === 'REVIEW' ? <ChangeCard title="검수 중인 수정 내용" before={fieldsOf(e)} after={e.manage.form} /> : null}
        <View style={{ gap: space.xs }}>
          <Text accessibilityRole="header" style={type.eventTitle}>
            {e.title}
          </Text>
          <Text style={[type.bodyStrong, { color: color.subStrong }]}>{e.source?.details?.format ?? [kindsLabel(e.kinds), ...e.genres.map((g) => GENRES[g])].join(', ')}</Text>
          {badges.length ? (
            <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.xs, paddingTop: space.xs }}>
              {badges.map((b) => (
                <Badge key={b.label} small label={b.label} tone={b.tone} />
              ))}
            </View>
          ) : null}
        </View>
        {isPublic && !reviewing ? (
          <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.lg }}>
            {e.status === 'PUBLISHED' && (!ended(e) || e.likedByMe) ? <CountAction icon="heart" label={`${e.likeCount}`} name={`좋아요 ${e.likeCount}`} on={e.likedByMe} onPress={toggleLike} /> : null}
            <CountAction icon="comment" label={`${e.commentCount}`} name={`댓글 ${e.commentCount}`} onPress={toComments} />
            {share ? <CountAction icon="share" label="공유" onPress={() => setSharing(true)} /> : null}
            {/* 취소된 행사는 스크랩을 빼기만 할 수 있다 */}
            {e.status === 'PUBLISHED' || e.scrappedByMe ? (
              <View style={{ marginLeft: 'auto' }}>
                <CountAction icon="scrap" label="스크랩" on={e.scrappedByMe} onPress={toggleScrap} />
              </View>
            ) : null}
          </View>
        ) : null}
        <KeyBox event={e} />
        {reviewing && e.paid && e.manage?.form.applyMethod === 'IN_APP' ? <AccountCheck eventId={eventId} /> : null}
        <EventSections event={e} position={isPublic && !reviewing} poster={!!poster} />
        {isPublic && !reviewing && canMark(e) ? <AppliedMark event={e} loggedIn={!!me.data} /> : null}
        <Notes event={e} />
        <View>
          {isPublic && !reviewing && !e.manage ? <Button variant="plain" label="신고하기" onPress={report} /> : null}
          {e.source && isPublic ? <Button variant="plain" label="주최자이신가요? 수정이나 내림 요청하기" onPress={() => contactUs(`SCENE 행사 수정 요청: ${e.title}`)} /> : null}
        </View>
      </ScrollView>
      {!reviewing && poster ? <FloatingBack onPress={back} /> : null}
      {sharing && share ? <ShareSheet title={e.title} url={share} onClose={() => setSharing(false)} /> : null}
      {viewing ? <PhotoViewer photos={posters} label={`${e.title} 포스터`} onClose={() => setViewing(false)} /> : null}
    </Screen>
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
  const toggle = (on: boolean) => (loggedIn ? mark(on) : loginThenReturn(`/events/${e.eventId}`));
  return (
    <View style={styles.mark}>
      <SwitchRow label={MARK.label(e)} sub={MARK.sub(e)} value={!!e.appliedMark} onChange={toggle} />
      {e.appliedMark && whereApplied(e) ? <InfoRow label={MARK.edit(e)} value={MARK.editWhere(e)} onPress={() => openLink(whereApplied(e))} /> : null}
    </View>
  );
}

/** 카드 아래 안내 */
function Notes({ event: e }: { event: EventDetail }) {
  const lines = noteLines(e);
  return lines.length ? <Note>{lines.join(' ')}</Note> : null;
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
const hasBar = (e: EventDetail) => !!e.manage?.manageable || e.status === 'CANCELED' || applyStep(e) !== 'NONE';

/** 아래 바의 상태 글이 커지는 한도. 더 커지면 작은 화면에서 본문이 가려진다 */
const BAR_SCALE = 1.6;

/** 아래 바: 왼쪽은 상태 두 줄, 오른쪽은 버튼 */
function BarRow({ title, note, applied, children }: { title: string; note?: string; applied?: boolean; children: ReactNode }) {
  // 글씨를 크게 쓰면 나란히 놓을 자리가 없어 위아래로 쌓는다
  const stacked = useWindowDimensions().fontScale > 1.3;
  return (
    <View style={{ flexDirection: stacked ? 'column' : 'row', alignItems: stacked ? 'stretch' : 'center', gap: 14 }}>
      <View style={{ flex: stacked ? undefined : 1, gap: 2 }}>
        <Text maxFontSizeMultiplier={BAR_SCALE} style={[type.eventRow, applied && { color: color.applied }]}>{title}</Text>
        {note ? <Text maxFontSizeMultiplier={BAR_SCALE} style={[type.tinySub, { color: color.subStrong }]}>{note}</Text> : null}
      </View>
      {children}
    </View>
  );
}

/** 아래 버튼. 관리하는 사람에게는 관리가 먼저고, 신청도 할 수 있다 */
function ApplyBar({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const manage = () => router.push(`/events/${e.eventId}/manage`);
  const step = applyStep(e);
  // 모은 행사는 서비스 관리자 모두가 관리하므로, 관리자도 회원이 보는 버튼을 그대로 본다
  if (e.manage?.manageable && e.source) {
    return (
      <>
        <ApplyBar event={{ ...e, manage: undefined }} loggedIn={loggedIn} />
        <Button variant="plain" label="행사 관리하기" onPress={manage} />
      </>
    );
  }
  if (e.manage?.manageable) {
    const canApply = step === 'MINE' || step === 'OPEN';
    return (
      <>
        {canApply ? e.apply?.mine ? <InAppApply event={e} loggedIn /> : <Button variant="plain" label="나도 신청하기" onPress={() => router.push(`/events/${e.eventId}/apply`)} /> : null}
        <Button bar label="행사 관리하기" onPress={manage} />
      </>
    );
  }
  const target = applyTarget(e);
  if (target) return <OutsideApply event={e} target={target} loggedIn={loggedIn} />;
  return step === 'NONE' ? null : <InAppApply event={e} loggedIn={loggedIn} />;
}

/** S-23G 앱 밖에서 신청하는 행사와, 신청할 수 없게 된 행사. 신청할 곳이 여럿이면(종목마다 폼이 다름) 고르게 한다 */
function OutsideApply({ event: e, target, loggedIn }: { event: EventDetail; target: ApplyTarget; loggedIn: boolean }) {
  const [picking, setPicking] = useState(false);
  const [leaving, setLeaving] = useState<string>();
  const [asking, setAsking] = useState(false);
  const mark = useMark(e.eventId);
  const askLater = useAskOnReturn(e.eventId, () => setAsking(true));
  const leave = (url: string) => {
    countLinkOpen(e.eventId);
    if (loggedIn && canMark(e) && !e.appliedMark) askLater();
    openLink(url);
  };
  // 인스타 게시물은 신청 화면이 아니라 원본 공지라, 나가기 전에 알린다
  const go = (url: string) => (isInstagram(url) ? setLeaving(url) : leave(url));
  const press = () => {
    if (target.go === 'others') router.navigate(isClass(e.kinds) ? '/events?tab=class' : '/events');
    else if (target.go === 'origin') openLink(target.url);
    else if (target.go === 'pick') setPicking(true);
    else if (target.url) go(target.url);
  };
  return (
    <>
      <BarRow {...target}>
        <Button bar variant={target.go === 'others' ? 'secondary' : 'primary'} label={target.label} onPress={press} />
      </BarRow>
      {picking ? (
        <Sheet title={`어디에 ${applyWord(e)}할까요?`} onClose={() => setPicking(false)}>
          <View>
            {applyLinks(e).map((l) => (
              <SheetMenuRow
                key={`${l.label}${l.url}`}
                label={l.label}
                icon="external"
                onPress={() => {
                  setPicking(false);
                  afterSheet(() => go(l.url));
                }}
              />
            ))}
            <SheetMenuRow last label="닫기" onPress={() => setPicking(false)} />
          </View>
        </Sheet>
      ) : null}
      {leaving ? (
        <Sheet title="원본 공지로 이동할까요?" message={leaveNote(e)} onClose={() => setLeaving(undefined)}>
          <Pair
            no="돌아가기"
            onNo={() => setLeaving(undefined)}
            yes="이동하기"
            onYes={() => {
              setLeaving(undefined);
              leave(leaving);
            }}
          />
        </Sheet>
      ) : null}
      {asking ? (
        <Sheet title={applyWord(e) === '예매' ? '예매를 마쳤나요?' : '신청을 마쳤나요?'} message={`표시해 두면 목록과 달력에 '${APPLIED.label}'로 보여요. 나만 볼 수 있고, 행사 상세에서 언제든 바꿀 수 있어요.`} onClose={() => setAsking(false)}>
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
      <BarRow applied title={APPLIED.label} note={note}>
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
  mark: { marginTop: space.sm, borderWidth: 1, borderColor: color.lineStrong, borderRadius: radius.lg, paddingHorizontal: space.lg, overflow: 'hidden' },
});
