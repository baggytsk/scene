import { useLocalSearchParams, usePathname } from 'expo-router';
import { useState, type ReactNode } from 'react';
import { ApiError, messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { GENRES, REGIONS } from '../club/codes';
import { useCancelApplication, useEvent, useLikeEvent, type EventDetail } from '../event/api';
import { EVENT_KINDS, isInstagram, manageStatus, seatsLabel } from '../event/codes';
import { CLOSED_LABELS, applyStep, badgeOf, cancelQuestion, externalClosed, feeOf, fieldsOf } from '../event/detail';
import { AccountCheck, ApproveBar, ChangeCard, RejectReview } from '../event/ReviewBar';
import { monthDay } from '../reservation/seoul';
import { goBackOr } from '../ui/kit';
import { ask, toast } from '../web/dialog';
import { EventSocial } from '../web/EventSocial';
import { closingLine, domainOf, whenRange } from '../web/format';
import { Go, Out } from '../web/Go';
import { Icon } from '../web/Icon';
import { Page, correctionMail, removalMail } from '../web/Page';
import { Empty, Failed, Loading, Poster } from '../web/parts';
import { ReportDialog } from '../web/ReportDialog';

/** 웹 행사 상세. 공유 링크 · 알림이 여기로 온다. 로그인하지 않아도 본다 */
export default function EventScreen() {
  const { eventId } = useLocalSearchParams<{ eventId: string }>();
  const me = useMe();
  const event = useEvent(eventId);
  // /events/…/comments로 왔으면 댓글까지 내려간다
  const [toComments] = useState(usePathname().endsWith('/comments'));
  const [rejecting, setRejecting] = useState(false);

  if (event.isPending) {
    return (
      <Page title="행사">
        <Loading what="행사를" />
      </Page>
    );
  }
  if (!event.data) {
    // 검수 중 · 반려 · 지움을 구분해 알리지 않는다
    const gone = event.error instanceof ApiError && [400, 404].includes(event.error.problem.status);
    return (
      <Page title="행사">
        {gone ? (
          <Empty
            title="볼 수 없는 행사예요"
            action={
              <Go className="secondary" href="/events" how="navigate">
                행사 둘러보기
              </Go>
            }
          >
            지워졌거나 아직 공개되지 않은 행사예요.
          </Empty>
        ) : (
          <Failed error={event.error} onRetry={() => void event.refetch()} />
        )}
      </Page>
    );
  }
  const e = event.data;
  const review = e.manage?.review;
  const reviewing = !!me.data?.serviceAdmin && review?.status === 'REVIEW' ? review : undefined;
  const done = () => goBackOr('/admin/reviews');
  if (rejecting && reviewing) {
    return <RejectReview event={e} review={reviewing} onDone={done} onBack={() => setRejecting(false)} />;
  }
  return (
    <Page title={e.title}>
      {reviewing ? (
        // 검수는 앱과 같은 부품을 쓴다. 관리자 화면을 새로 그릴 때(PR 5) 함께 바꾼다
        <div className="panel review">
          <h2>검수</h2>
          {review?.kind === 'CHANGE' ? <ChangeCard title="검수 중인 수정 내용" before={fieldsOf(e)} after={e.manage!.form} /> : null}
          {e.paid && e.manage?.form.applyMethod === 'IN_APP' ? <AccountCheck eventId={eventId} /> : null}
          <ApproveBar event={e} review={reviewing} onDone={done} onReject={() => setRejecting(true)} />
        </div>
      ) : null}
      <Detail event={e} loggedIn={!!me.data} reviewing={!!reviewing} />
      {!reviewing && (e.status === 'PUBLISHED' || e.status === 'CANCELED') ? <EventSocial event={e} myId={me.data?.publicId} focus={toComments} /> : null}
    </Page>
  );
}

function Detail({ event: e, loggedIn, reviewing }: { event: EventDetail; loggedIn: boolean; reviewing: boolean }) {
  const [at, setAt] = useState(0);
  const poster = e.posters[at] ?? e.posters[0];
  const review = e.manage?.review;
  const isPublic = e.status === 'PUBLISHED' || e.status === 'CANCELED';
  return (
    <>
      <div className="detail">
        <div className="detail-poster">
          {poster ? (
            <Out className="poster-link" href={poster.url} aria-label={`${e.title} 포스터 크게 보기, 새 창`}>
              <Poster url={poster.url} title={e.title} kind={e.kind} eager />
            </Out>
          ) : (
            <Poster title={e.title} kind={e.kind} />
          )}
          {e.posters.length > 1 ? (
            <div className="poster-picks">
              {e.posters.map((p, i) => (
                <button key={p.photoId} type="button" aria-pressed={i === at} aria-label={`포스터 ${i + 1}`} onClick={() => setAt(i)}>
                  <img src={p.thumbnailUrl} alt="" />
                </button>
              ))}
            </div>
          ) : null}
          {e.source ? (
            <p className="source">
              {`${poster ? '포스터 출처' : '출처'}: ${e.host.nickname ?? '주최자'} 게시물`}
              <br />
              {e.source.url ? (
                <>
                  <Out href={e.source.url}>원본 게시물 보기, 외부 사이트</Out>
                  <br />
                </>
              ) : null}
              {poster ? <a href={removalMail(e.title)}>포스터 삭제 요청</a> : null}
            </p>
          ) : null}
        </div>
        <div>
          <div className="tags">
            {[EVENT_KINDS[e.kind], ...e.genres.map((g) => GENRES[g]), REGIONS[e.region]].map((t) => (
              <span key={t} className="tag">
                {t}
              </span>
            ))}
          </div>
          <h1>{e.title}</h1>
          <Badge event={e} />
          {!isPublic && review?.status === 'REJECTED' && review.rejectReason ? <p className="notice">{`반려 사유: ${review.rejectReason}`}</p> : null}
          {e.description ? <p className="lead prose">{e.description}</p> : null}
          <Info event={e} />
          <ApplyNotice event={e} />
          {reviewing ? null : <Actions event={e} loggedIn={loggedIn} />}
        </div>
      </div>
      {reviewing ? null : (
        <div className="mobile-cta">
          <ApplyButton event={e} loggedIn={loggedIn} />
        </div>
      )}
    </>
  );
}

/** 평소와 다른 상태만 제목 아래에 적는다 */
function Badge({ event: e }: { event: EventDetail }) {
  const text = e.status === 'PUBLISHED' ? (applyStep(e) === 'ENDED' ? badgeOf(e) : e.manage?.manageable ? manageStatus(e.status, e.manage.review) : undefined) : e.status === 'CANCELED' ? badgeOf(e) : manageStatus(e.status, e.manage?.review);
  return text ? <p className="status">{text}</p> : null;
}

function Info({ event: e }: { event: EventDetail }) {
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(e.address);
      toast('주소를 복사했어요');
    } catch {
      toast('주소를 복사하지 못했어요');
    }
  };
  const { club, nickname } = e.host;
  const closesAt = e.applyMethod === 'EXTERNAL' ? e.externalClosesAt : e.apply?.closesAt;
  const seats = e.apply?.tickets.length ? seatsLabel(e.apply.tickets) : undefined;
  return (
    <dl className="info">
      <Row name="일시">{whenRange(e)}</Row>
      <Row name="장소">
        <span className="place">{[e.placeName, e.address].filter(Boolean).join(', ')}</span>
        {e.address ? (
          <button className="copybtn" type="button" onClick={copy}>
            <Icon name="copy" size={16} />
            주소 복사
          </button>
        ) : null}
      </Row>
      <Row name="주최">{club ? <Go href={`/clubs/${club.clubId}`}>{club.name}</Go> : (nickname ?? '(탈퇴한 회원)')}</Row>
      <Row name="참가비">{feeOf(e)}</Row>
      {closesAt ? <Row name="신청 마감">{closingLine(closesAt)}</Row> : null}
      <Row name="신청 방식">{methodOf(e)}</Row>
      {seats ? <Row name="신청 현황">{seats}</Row> : null}
      {e.paid ? <Row name="환불">환불은 주최자에게 문의해 주세요.</Row> : null}
      {e.lineup ? <Row name="라인업">{e.lineup}</Row> : null}
      {e.eligibility ? <Row name="참가 자격">{e.eligibility}</Row> : null}
      {e.notes ? <Row name="유의사항">{e.notes}</Row> : null}
    </dl>
  );
}

function Row({ name, children }: { name: string; children: ReactNode }) {
  return (
    <div className="info-row">
      <dt>{name}</dt>
      <dd className="prose">{children}</dd>
    </div>
  );
}

function methodOf(e: EventDetail): string {
  const onsite = e.onsiteAlso ? ' 현장에서도 신청할 수 있어요.' : '';
  if (e.applyMethod === 'ONSITE') return '신청은 현장에서 받아요.';
  if (e.applyMethod === 'IN_APP') return `SCENE에서 신청해요.${onsite}`;
  if (externalClosed(e)) return e.onsiteAlso ? '사전 신청은 끝났고 현장에서 접수해요.' : '사전 신청이 끝났어요.';
  return `${isInstagram(e.externalUrl) ? '주최자 원본 게시물에서' : '주최자의 신청 페이지에서'} 신청해요. SCENE에서는 신청이 접수되지 않아요.${onsite}`;
}

/** 신청 버튼 위 안내 */
function ApplyNotice({ event: e }: { event: EventDetail }) {
  const step = applyStep(e);
  return (
    <>
      {step === 'EXTERNAL' ? (
        <div className="notice">
          <b>{`${domainOf(e.externalUrl) ?? '원본'}으로 이동해요.`}</b> 신청, 입금, 취소는 주최자 안내를 따라 주세요.
        </div>
      ) : null}
      {e.source ? (
        <p className="where">
          {`공개된 게시물을 보고 ${monthDay(e.source.checkedOn)}에 정리했어요. 신청 전에 원본을 확인해 주세요. `}
          <a href={correctionMail(e.title)}>주최자 수정 요청</a>
        </p>
      ) : null}
    </>
  );
}

/** 신청 · 좋아요 · 공유 · 신고 */
function Actions({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const like = useLikeEvent(e.eventId);
  const [reporting, setReporting] = useState(false);
  const here = `/events/${e.eventId}`;
  const share = e.status === 'PUBLISHED' ? e.shareUrl : undefined;
  const toggle = () => (loggedIn ? like.mutate(!e.likedByMe, { onError: (error) => toast(messageOf(error)) }) : loginThenReturn(here));
  const doShare = async () => {
    if (!share) return;
    if (navigator.share) {
      try {
        await navigator.share({ title: e.title, url: share });
        return;
      } catch (error) {
        if (error instanceof Error && error.name === 'AbortError') return;
      }
    }
    try {
      await navigator.clipboard.writeText(share);
      toast('링크를 복사했어요');
    } catch {
      toast(share);
    }
  };
  const isPublic = e.status === 'PUBLISHED' || e.status === 'CANCELED';
  return (
    <>
      <div className="actions">
        <div className="cta">
          <ApplyButton event={e} loggedIn={loggedIn} />
        </div>
        {e.status === 'PUBLISHED' ? (
          <button className="secondary" type="button" aria-pressed={e.likedByMe} onClick={toggle}>
            <Icon name="heart" filled={e.likedByMe} />
            {`좋아요 ${e.likeCount}`}
          </button>
        ) : null}
        {share ? (
          <button className="secondary" type="button" onClick={doShare}>
            <Icon name="share" />
            공유
          </button>
        ) : null}
      </div>
      {isPublic && !e.manage ? (
        <button className="textbtn report" type="button" onClick={() => (loggedIn ? setReporting(true) : loginThenReturn(here))}>
          행사 신고
        </button>
      ) : null}
      {reporting ? <ReportDialog title="행사 신고" target={{ type: 'EVENT', id: e.eventId }} onClose={() => setReporting(false)} /> : null}
    </>
  );
}

/** 신청 버튼. 관리하는 사람에게는 관리가 먼저다 */
function ApplyButton({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const cancel = useCancelApplication(e.eventId);
  const step = applyStep(e);
  const applyHref = `/events/${e.eventId}/apply`;
  const manage = e.manage?.manageable ? (
    <Go className={e.source ? 'secondary' : 'primary'} href={`/events/${e.eventId}/manage`}>
      행사 관리하기
    </Go>
  ) : null;
  if (manage && !e.source) {
    return (
      <>
        {manage}
        {step === 'OPEN' ? (
          <Go className="secondary" href={applyHref}>
            나도 신청하기
          </Go>
        ) : step === 'MINE' ? (
          <Mine event={e} cancel={cancel} />
        ) : null}
      </>
    );
  }
  const button = () => {
    switch (step) {
      case 'NONE':
        return null;
      case 'ENDED':
        return (
          <button className="primary" type="button" disabled>
            끝난 행사예요
          </button>
        );
      case 'EXTERNAL':
        return (
          <Out className="primary" href={e.externalUrl}>
            {isInstagram(e.externalUrl) ? '원본 게시물에서 신청하기' : '신청 페이지에서 신청하기'}
            <Icon name="external" size={18} />
          </Out>
        );
      case 'EXTERNAL_CLOSED':
        // 마감 뒤에도 원본은 볼 수 있게 (참가 마감 뒤 관람 예매만 받는 행사도 있다)
        return (
          <Out className="secondary" href={e.instagramUrl ?? e.externalUrl}>
            신청이 마감됐어요, 원본 보기
            <Icon name="external" size={18} />
          </Out>
        );
      case 'MINE':
        return <Mine event={e} cancel={cancel} />;
      case 'OPEN':
        return loggedIn ? (
          <Go className="primary" href={applyHref}>
            신청하기
          </Go>
        ) : (
          <button className="primary" type="button" onClick={() => loginThenReturn(`/events/${e.eventId}`)}>
            로그인하고 신청하기
          </button>
        );
      default:
        return (
          <button className="primary" type="button" disabled>
            {CLOSED_LABELS[step]}
          </button>
        );
    }
  };
  return (
    <>
      {button()}
      {manage}
    </>
  );
}

function Mine({ event: e, cancel }: { event: EventDetail; cancel: ReturnType<typeof useCancelApplication> }) {
  const apply = e.apply!;
  const mine = apply.tickets.find((t) => t.ticketId === apply.mine?.ticketId);
  const closed = !!apply.closesAt && Date.parse(apply.closesAt) <= Date.now();
  const doCancel = async () => {
    if (!(await ask(...cancelQuestion(!!mine && mine.price > 0)))) return;
    try {
      await cancel.mutateAsync();
      toast('신청을 취소했어요');
    } catch (error) {
      toast(messageOf(error));
    }
  };
  return (
    <>
      <p className="mine">{`신청완료${mine ? `, ${mine.name}` : ''}${closed ? ', 마감이 지나 취소할 수 없어요' : ''}`}</p>
      {closed ? null : (
        <button className="secondary" type="button" onClick={doCancel} disabled={cancel.isPending}>
          신청 취소하기
        </button>
      )}
    </>
  );
}
