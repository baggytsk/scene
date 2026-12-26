import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { contactUs } from '../contact';
import { useMe } from '../auth/session';
import { GENRES } from '../club/codes';
import { useCancelApplication, useEvent, useLikeEvent, useMarkApplied, useScrapEvent, type EventDetail } from '../event/api';
import { isInstagram, kindsLabel, manageStatus, openLink } from '../event/codes';
import { countLinkOpen, useCountView } from '../event/count';
import { CLOSED_LABELS, MARK, applyStep, badgeOf, canMark, cancelQuestion, detailTitle, fieldsOf, noteLines } from '../event/detail';
import { PhotoViewer } from '../PhotoPager';
import { AccountCheck, ApproveBar, ChangeCard, RejectReview } from '../event/ReviewBar';
import { CancelNote, EventSections, KeyBox } from '../event/EventSections';
import { applyLinks, applyNote, closingOf, dmOf, originOf, whereApplied } from '../event/sections';
import { useAskOnReturn } from '../event/returned';
import { ReportSheet } from '../report/ReportMenu';
import { canShareToKakao, shareToKakao } from '../share/kakaoShare';
import { shareLink } from '../share/shareLink';
import { CountAction, EventPoster } from '../ui/blocks';
import { Badge, Button, Card, CardSub, Empty, ErrorState, Header, IconButton, InfoRow, Loading, MenuCard, Note, Row, Screen, Sheet, SwitchRow, Text, afterSheet, confirm, goBackOr, notify } from '../ui/kit';
import { color, space, type } from '../ui/tokens';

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
  const [reporting, setReporting] = useState(false);
  const [sharing, setSharing] = useState(false);
  const toComments = () => router.push(`/events/${eventId}/comments`);

  if (event.isPending) return <Loading />;
  if (!event.data) {
    // 검수 중 · 반려 · 지움을 구분해 알리지 않는다
    const gone = event.error instanceof ApiError && [400, 404].includes(event.error.problem.status);
    return (
      <Screen>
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
  const done = () => goBackOr('/admin/reviews');
  if (rejecting && reviewing && review) {
    return <RejectReview event={e} review={review} onDone={done} onBack={() => setRejecting(false)} />;
  }

  return (
    <Screen bar footer={reviewing && review ? <ApproveBar event={e} review={review} onDone={done} onReject={() => setRejecting(true)} /> : <ApplyBar event={e} loggedIn={!!me.data} />}>
      <Header
        title={reviewing ? '검수' : detailTitle(e)}
        onBack={() => goBackOr('/events')}
        right={
          <View style={{ flexDirection: 'row' }}>
            {share ? <IconButton icon="share" name="공유" onPress={() => (canShareToKakao ? setSharing(true) : void shareLink(e.title, share))} /> : null}
            {isPublic && !reviewing && !e.manage ? <IconButton icon="more" name="더 보기" onPress={() => (me.data ? setReporting(true) : loginThenReturn(`/events/${eventId}`))} /> : null}
          </View>
        }
      />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: 14, paddingBottom: space.xxl }}>
        {!reviewing && e.manage && !isPublic ? (
          <Notice title={manageStatus(e.status, review)} sub={review?.status === 'REJECTED' && review.rejectReason ? `사유: ${review.rejectReason}` : undefined} />
        ) : null}
        {e.manage && review?.kind === 'CHANGE' && review.status === 'REVIEW' ? <ChangeCard title="검수 중인 수정 내용" before={fieldsOf(e)} after={e.manage.form} /> : null}
        <EventPoster
          photo={e.posters[0]?.url}
          count={e.posters.length}
          credit={e.source ? `포스터 출처 ${e.source.details?.account ? `@${e.source.details.account}` : (e.host.nickname ?? '주최자 게시물')}` : undefined}
          onOrigin={e.source?.url ? () => openLink(e.source?.url) : undefined}
          onPhoto={() => setViewing(true)}
        />
        <View style={{ gap: space.xs }}>
          {badge ? (
            <View style={{ flexDirection: 'row', gap: space.xs, paddingBottom: space.xs }}>
              <Badge label={badge} />
              {e.appliedMark && !canMark(e) ? <Badge label="신청완료" tone="strong" /> : null}
            </View>
          ) : null}
          <Text accessibilityRole="header" style={type.eventTitle}>
            {e.title}
          </Text>
          <Text style={[type.bodyStrong, { color: color.subStrong }]}>{e.source?.details?.format ?? [kindsLabel(e.kinds), ...e.genres.map((g) => GENRES[g])].join(', ')}</Text>
        </View>
        {isPublic && !reviewing ? (
          <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.lg }}>
            {e.status === 'PUBLISHED' ? <CountAction icon="heart" label={`${e.likeCount}`} name={`좋아요 ${e.likeCount}`} on={e.likedByMe} onPress={toggleLike} /> : null}
            <CountAction icon="comment" label={`${e.commentCount}`} name={`댓글 ${e.commentCount}`} onPress={toComments} />
            {/* 취소된 행사는 스크랩을 빼기만 할 수 있다 */}
            {e.status === 'PUBLISHED' || e.scrappedByMe ? (
              <View style={{ marginLeft: 'auto' }}>
                <CountAction icon="scrap" label="스크랩" on={e.scrappedByMe} onPress={toggleScrap} />
              </View>
            ) : null}
          </View>
        ) : null}
        <KeyBox event={e} />
        {isPublic && !reviewing && canMark(e) ? <AppliedMark event={e} loggedIn={!!me.data} /> : null}
        {reviewing && e.paid && e.manage?.form.applyMethod === 'IN_APP' ? <AccountCheck eventId={eventId} /> : null}
        <EventSections event={e} />
        <Notes event={e} />
        {e.source && isPublic ? <Button variant="plain" label="주최자이신가요? 수정이나 내림 요청하기" onPress={() => contactUs(`SCENE 행사 수정 요청: ${e.title}`)} /> : null}
      </ScrollView>
      {reporting ? <ReportSheet title="행사" target={{ type: 'EVENT', id: eventId }} onClose={() => setReporting(false)} /> : null}
      {sharing && share ? (
        <Sheet title="공유하기" onClose={() => setSharing(false)}>
          <Button
            label="카카오톡으로 공유하기"
            onPress={() => {
              setSharing(false);
              afterSheet(() => void shareToKakao(e.title, share));
            }}
          />
          <Button
            variant="secondary"
            label="다른 방법으로 공유하기"
            onPress={() => {
              setSharing(false);
              afterSheet(() => void shareLink(e.title, share));
            }}
          />
        </Sheet>
      ) : null}
      {viewing ? <PhotoViewer photos={e.posters} label={`${e.title} 포스터`} onClose={() => setViewing(false)} /> : null}
    </Screen>
  );
}

/** 앱 밖에서 신청한 행사에 직접 남기는 표시 */
function AppliedMark({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const mark = useMarkApplied(e.eventId);
  const toggle = (on: boolean) => (loggedIn ? mark.mutate(on, { onError: (error) => notify('다시 해 주세요', messageOf(error)) }) : loginThenReturn(`/events/${e.eventId}`));
  return (
    <MenuCard>
      <SwitchRow label={MARK.label} sub={MARK.sub} value={e.appliedMark} onChange={toggle} />
      {e.appliedMark && whereApplied(e) ? <InfoRow label={MARK.edit} value={MARK.editWhere} onPress={() => openLink(whereApplied(e))} /> : null}
    </MenuCard>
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

/** 아래 버튼. 관리하는 사람에게는 관리가 먼저고, 신청도 할 수 있다 */
function ApplyBar({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const manage = () => router.push(`/events/${e.eventId}/manage`);
  const step = applyStep(e);
  // 모은 행사는 서비스 관리자 모두가 관리하므로, 관리자도 회원이 보는 버튼을 그대로 본다
  if (e.manage?.manageable && e.source) {
    return (
      <>
        <Button variant="plain" label="행사 관리하기" onPress={manage} />
        <ApplyBar event={{ ...e, manage: undefined }} loggedIn={loggedIn} />
      </>
    );
  }
  if (e.manage?.manageable) {
    const canApply = step === 'MINE' || step === 'OPEN';
    return (
      <>
        {canApply ? e.apply?.mine ? <InAppApply event={e} loggedIn /> : <Button variant="plain" label="나도 신청하기" onPress={() => router.push(`/events/${e.eventId}/apply`)} /> : null}
        <Button label="행사 관리하기" onPress={manage} />
      </>
    );
  }
  switch (step) {
    case 'NONE':
      return null;
    case 'ENDED':
      return <Button label="지난 행사" onPress={() => undefined} disabled />;
    case 'EXTERNAL_CLOSED':
      // 원본은 포스터 위와 본문 끝에서 볼 수 있다
      return <Button label="신청 마감" onPress={() => undefined} disabled />;
    case 'EXTERNAL':
      return <OutsideApply event={e} loggedIn={loggedIn} />;
    default:
      return <InAppApply event={e} loggedIn={loggedIn} />;
  }
}

/** S-23G 앱 밖에서 신청하는 행사. 신청할 곳이 여럿이면(종목마다 폼이 다름) 고르게 한다 */
function OutsideApply({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const [picking, setPicking] = useState(false);
  const [leaving, setLeaving] = useState<string>();
  const [asking, setAsking] = useState(false);
  const mark = useMarkApplied(e.eventId);
  const askLater = useAskOnReturn(e.eventId, () => setAsking(true));
  const links = applyLinks(e);
  const dm = dmOf(e);
  // 인스타 게시물은 신청 화면이 아니라 원본 공지라, 나가기 전에 알린다
  const leave = (url: string) => {
    countLinkOpen(e.eventId);
    if (loggedIn && !e.appliedMark) askLater();
    openLink(url);
  };
  const go = (url: string) => (isInstagram(url) ? setLeaving(url) : leave(url));
  if (!links.length) return <Button variant="secondary" label="원본 공지 보기" onPress={() => openLink(originOf(e) ?? e.externalUrl)} />;
  return (
    <>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.lg }}>
        <View style={{ flex: 1, gap: 2 }}>
          <Text style={type.eventRow}>{closingOf(e)?.main ?? '앱 밖에서 신청'}</Text>
          <Text style={[type.tinySub, { color: color.sub }]}>{applyNote(e)}</Text>
        </View>
        <View style={{ width: '46%' }}>
          <Button label="신청하러 가기" onPress={() => (links.length > 1 ? setPicking(true) : go(links[0].url))} />
        </View>
      </View>
      {picking ? (
        <Sheet title="어디에 신청할까요?" onClose={() => setPicking(false)}>
          <View>
            {links.map((l) => (
              <Row key={`${l.label}${l.url}`} title={l.label} lines={2} onPress={() => {
                  setPicking(false);
                  afterSheet(() => go(l.url));
                }} />
            ))}
          </View>
        </Sheet>
      ) : null}
      {leaving ? (
        <Sheet title={dm ? 'DM으로 신청해요' : '원본 게시물로 이동할까요?'} message={dm ? `${dm.account ? `@${dm.account}에` : '주최자에게'} DM을 보내 신청해요. SCENE에서는 신청이 접수되지 않아요. 신청했다면 돌아와서 표시해 주세요.` : '신청은 주최자 인스타그램에서 진행돼요. SCENE에서는 신청이 접수되지 않아요.'} onClose={() => setLeaving(undefined)}>
          <Button
            label="이동하기"
            onPress={() => {
              setLeaving(undefined);
              leave(dm?.url ?? leaving);
            }}
          />
          <Button variant="secondary" label="돌아가기" onPress={() => setLeaving(undefined)} />
        </Sheet>
      ) : null}
      {asking ? (
        <Sheet title="신청하셨나요?" message="표시해 두면 내 일정에서 볼 수 있어요. 나만 볼 수 있어요." onClose={() => setAsking(false)}>
          <Button
            label="신청했어요"
            onPress={() => {
              setAsking(false);
              mark.mutate(true, { onError: (error) => afterSheet(() => notify('다시 해 주세요', messageOf(error))) });
            }}
          />
          <Button variant="secondary" label="아직이에요" onPress={() => setAsking(false)} />
        </Sheet>
      ) : null}
    </>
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
    return (
      <>
        <Note>{`신청했어요${mine ? `, ${mine.name}` : ''}${closed ? ', 마감이 지나 앱에서 취소할 수 없어요' : ''}`}</Note>
        {closed ? null : <Button variant="secondary" label="신청 취소하기" onPress={doCancel} busy={cancel.isPending} />}
        <CancelNote closesAt={apply.closesAt} />
      </>
    );
  }
  if (apply.state !== 'OPEN') return <Button label={CLOSED_LABELS[apply.state]} onPress={() => undefined} disabled />;
  return (
    <Button
      label={loggedIn ? '신청하기' : '로그인하고 신청하기'}
      onPress={() => (loggedIn ? router.push(`/events/${e.eventId}/apply`) : loginThenReturn(`/events/${e.eventId}`))}
    />
  );
}
