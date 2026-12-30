import { useLocalSearchParams, usePathname } from 'expo-router';
import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { ApiError, messageOf } from '../api/errors';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { GENRES } from '../club/codes';
import { useCancelApplication, useEvent, useLikeEvent, useMarkApplied, useScrapEvent, type EventDetail } from '../event/api';
import { isClass, isInstagram, kindsLabel, manageStatus } from '../event/codes';
import { countLinkOpen, useCountView } from '../event/count';
import { useEventCreation } from '../event/creation';
import { CLOSED_LABELS, MARK, applyStep, applyWord, badgeOf, canMark, cancelQuestion, ended, fieldsOf, oneDayOpen } from '../event/detail';
import { APPLIED, applyLinks, applyTarget, cancelNote, leaveNote, whereApplied, type ApplyTarget } from '../event/sections';
import { AccountCheck, ApproveBar, ChangeCard, RejectReview } from '../event/ReviewBar';
import { monthDay } from '../reservation/seoul';
import { goBackOr } from '../ui/kit';
import { Dialog, ask, toast } from '../web/dialog';
import { EventSections, KeyBox } from '../web/EventSections';
import { EventSocial } from '../web/EventSocial';
import { Go, Out } from '../web/Go';
import { Icon } from '../web/Icon';
import { Page, correctionMail, removalMail } from '../web/Page';
import { Empty, Failed, Loading } from '../web/parts';
import { ReportDialog } from '../web/ReportDialog';

/** 웹 행사 상세. 공유 링크 · 알림이 여기로 온다. 로그인하지 않아도 본다 */
export default function EventScreen() {
  const { eventId } = useLocalSearchParams<{ eventId: string }>();
  const me = useMe();
  const event = useEvent(eventId);
  useCountView(eventId, event.data?.status === 'PUBLISHED' || event.data?.status === 'CANCELED');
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
            삭제됐거나 주소가 바뀐 행사예요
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
  const [viewing, setViewing] = useState(false);
  const poster = e.posters[at] ?? e.posters[0];
  const review = e.manage?.review;
  const isPublic = e.status === 'PUBLISHED' || e.status === 'CANCELED';
  const account = e.source?.details?.account;
  return (
    <>
      <div className={poster ? 'detail' : 'detail bare'}>
        {poster ? (
          <div className="detail-poster">
            <div className="ev-poster">
              <button type="button" aria-label={`${e.title} 포스터 크게 보기`} onClick={() => setViewing(true)}>
                <img src={poster.url} alt={`${e.title} 포스터`} />
              </button>
              {e.source?.url ? (
                <Out className="ev-poster-origin" href={e.source.url}>
                  원본 공지
                  <Icon name="external" size={14} />
                </Out>
              ) : null}
            </div>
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
                <span>{`포스터 출처 ${account ? `@${account}` : (e.host.nickname ?? '주최자 게시물')}`}</span>
                <a href={removalMail(e.title)}>포스터 삭제 요청</a>
              </p>
            ) : null}
            {viewing ? <PosterViewer src={poster.url} title={e.title} onClose={() => setViewing(false)} /> : null}
          </div>
        ) : null}
        <div>
          <Badge event={e} />
          <h1>{e.title}</h1>
          <p className="ev-format">{e.source?.details?.format ?? [kindsLabel(e.kinds), ...e.genres.map((g) => GENRES[g])].join(', ')}</p>
          {!isPublic && review?.status === 'REJECTED' && review.rejectReason ? <p className="notice">{`반려 사유: ${review.rejectReason}`}</p> : null}
          {reviewing || !isPublic ? null : <Actions event={e} loggedIn={loggedIn} />}
          <KeyBox event={e} />
          {isPublic && !reviewing && loggedIn && canMark(e) ? <AppliedMark event={e} loggedIn={loggedIn} /> : null}
          <EventSections event={e} />
          {e.source ? (
            <p className="where">
              {`공개된 게시물을 보고 ${monthDay(e.source.checkedOn)}에 정리했어요. 신청 전에 원본을 확인해 주세요. `}
              <a href={correctionMail(e.title)}>주최자 수정 요청</a>
            </p>
          ) : null}
          {reviewing || !isPublic || e.manage ? null : <Report event={e} loggedIn={loggedIn} />}
        </div>
      </div>
      {reviewing ? null : (
        <div className={poster ? 'apply-bar' : 'apply-bar bare'}>
          <ApplyButton event={e} loggedIn={loggedIn} />
        </div>
      )}
    </>
  );
}

/** 포스터 크게 보기. 바탕이나 Esc, 닫기 버튼으로 닫힌다 */
function PosterViewer({ src, title, onClose }: { src: string; title: string; onClose: () => void }) {
  const ref = useRef<HTMLDialogElement>(null);
  useLayoutEffect(() => {
    const dialog = ref.current;
    dialog?.showModal();
    return () => dialog?.close();
  }, []);
  return (
    <dialog
      ref={ref}
      className="sw ev-viewer"
      aria-label={`${title} 포스터 크게 보기`}
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
      onClick={(event) => event.target === ref.current && onClose()}
    >
      <img src={src} alt={`${title} 포스터`} />
      <button type="button" aria-label="포스터 닫기" onClick={onClose}>
        <Icon name="close" />
      </button>
    </dialog>
  );
}

/** 평소와 다른 상태만 제목 아래에 적는다 */
function Badge({ event: e }: { event: EventDetail }) {
  const text = e.status === 'PUBLISHED' ? (applyStep(e) === 'ENDED' ? badgeOf(e) : e.manage?.review?.kind === 'CHANGE' && e.manage.review.status !== 'APPROVED' ? manageStatus(e.status, e.manage.review) : undefined) : e.status === 'CANCELED' ? badgeOf(e) : manageStatus(e.status, e.manage?.review);
  const line = [text, e.appliedMark && !canMark(e) ? APPLIED.label : undefined, oneDayOpen(e) ? '원데이 신청 가능' : undefined].filter(Boolean).join(', ');
  return line ? <p className="status">{line}</p> : null;
}

/** 제목 아래 한 줄: 좋아요, 댓글, 공유, 스크랩. 신청은 아래에 늘 보이는 바에 */
function Actions({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const like = useLikeEvent(e.eventId);
  const scrap = useScrapEvent();
  const here = `/events/${e.eventId}`;
  const share = e.status === 'PUBLISHED' ? e.shareUrl : undefined;
  const failed = { onError: (error: unknown) => toast(messageOf(error)) };
  const toggle = () => (loggedIn ? like.mutate(!e.likedByMe, failed) : loginThenReturn(here));
  const toggleScrap = () => (loggedIn ? scrap.mutate({ eventId: e.eventId, on: !e.scrappedByMe }, failed) : loginThenReturn(here));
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
  return (
    <div className="ev-acts">
      {e.status === 'PUBLISHED' ? (
        loggedIn && (!ended(e) || e.likedByMe) ? (
          <button type="button" aria-pressed={e.likedByMe} aria-label={`좋아요 ${e.likeCount}`} onClick={toggle}>
            <Icon name="heart" size={18} filled={e.likedByMe} />
            {e.likeCount}
          </button>
        ) : (
          <span className="ev-like-count" aria-label={`좋아요 ${e.likeCount}`}>
            <Icon name="heart" size={18} />
            {e.likeCount}
          </span>
        )
      ) : null}
      <button type="button" aria-label={`댓글 ${e.commentCount}`} onClick={() => document.querySelector('.social')?.scrollIntoView({ behavior: 'smooth' })}>
        <Icon name="comment" size={18} />
        {e.commentCount}
      </button>
      {share ? (
        <button type="button" onClick={doShare}>
          <Icon name="share" size={18} />
          공유
        </button>
      ) : null}
      {/* 스크랩 켜고 끄기는 상세에서만. 게스트에게는 숨기고, 취소된 행사는 빼기만 할 수 있다 */}
      {loggedIn && (e.status === 'PUBLISHED' || e.scrappedByMe) ? (
        <button className="scrap" type="button" aria-pressed={e.scrappedByMe} onClick={toggleScrap}>
          <Icon name="scrap" size={18} filled={e.scrappedByMe} />
          스크랩
        </button>
      ) : null}
    </div>
  );
}

/** 앱 밖에서 신청한 행사에 직접 남기는 표시 */
function AppliedMark({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const mark = useMarkApplied(e.eventId);
  const toggle = () => (loggedIn ? mark.mutate(!e.appliedMark, { onError: (error) => toast(messageOf(error)) }) : loginThenReturn(`/events/${e.eventId}`));
  const where = e.appliedMark ? whereApplied(e) : undefined;
  return (
    <>
      <button className="switch-row" type="button" role="switch" aria-checked={!!e.appliedMark} aria-label={MARK.label(e)} aria-describedby="applied-mark" onClick={toggle}>
        <span>
          <b>{MARK.label(e)}</b>
          <small id="applied-mark">{MARK.sub(e)}</small>
        </span>
        <i aria-hidden />
      </button>
      {where ? (
        <Out className="ev-origin" href={where}>
          {`${MARK.edit(e)} (${MARK.editWhere(e)})`}
          <Icon name="next" size={16} />
        </Out>
      ) : null}
    </>
  );
}

function Report({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const [reporting, setReporting] = useState(false);
  return (
    <>
      <button className="textbtn report" type="button" onClick={() => (loggedIn ? setReporting(true) : loginThenReturn(`/events/${e.eventId}`))}>
        행사 신고
      </button>
      {reporting ? <ReportDialog title="행사 신고" target={{ type: 'EVENT', id: e.eventId }} onClose={() => setReporting(false)} /> : null}
    </>
  );
}

/** 신청 버튼. SCENE 안에서 받는 신청은 서버가 행사 만들기를 켰을 때만 (파일럿에서는 꺼짐) */
function ApplyButton({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const mark = useMarkApplied(e.eventId);
  const creation = useEventCreation();
  const [asking, setAsking] = useState(false);
  const pendingKey = `scene.externalApply.${e.eventId}`;
  const manage = e.manage?.manageable ? (
    <Go className={e.source ? 'textbtn apply-manage' : 'primary'} href={`/events/${e.eventId}/manage`}>
      행사 관리하기
    </Go>
  ) : null;

  // 외부 신청으로 나갔다가 돌아오면 신청을 마쳤는지 한 번만 묻는다
  useEffect(() => {
    const check = () => {
      if (document.visibilityState !== 'visible' || e.appliedMark || !canMark(e)) return;
      try {
        if (window.sessionStorage.getItem(pendingKey)) setAsking(true);
      } catch {
        // 저장소를 못 쓰면 복귀 확인만 빠진다
      }
    };
    // 로그인하고 돌아오면 화면이 새로 열려 위 신호가 오지 않는다
    if (loggedIn) check();
    document.addEventListener('visibilitychange', check);
    window.addEventListener('focus', check);
    return () => {
      document.removeEventListener('visibilitychange', check);
      window.removeEventListener('focus', check);
    };
  }, [e, loggedIn, pendingKey]);

  const arm = () => {
    try {
      window.sessionStorage.setItem(pendingKey, String(Date.now()));
    } catch {
      // 저장소를 못 쓰면 복귀 확인만 빠진다
    }
  };
  const disarm = () => {
    try {
      window.sessionStorage.removeItem(pendingKey);
    } catch {
      // 저장소를 못 쓰면 복귀 확인만 빠진다
    }
    setAsking(false);
  };
  const confirmApplied = () => {
    if (!loggedIn) {
      // 로그인 뒤 같은 상세로 돌아와 다시 묻는다
      setAsking(false);
      loginThenReturn(`/events/${e.eventId}`);
      return;
    }
    disarm();
    mark.mutate(true, { onError: (error) => toast(messageOf(error)) });
  };

  const target = applyTarget(e);
  return (
    <>
      {target ? <OutsideApply event={e} target={target} onLeave={arm} /> : creation.on ? <InAppApply event={e} loggedIn={loggedIn} managing={!!manage} /> : null}
      {manage}
      {asking ? (
        <Dialog title={applyWord(e) === '예매' ? '예매를 마쳤나요?' : '신청을 마쳤나요?'} message="신청했어요로 표시하면 목록과 달력에서 볼 수 있어요." onClose={disarm}>
          <button className="secondary" type="button" onClick={disarm}>
            아직이에요
          </button>
          <button className="primary" type="button" onClick={confirmApplied}>
            신청했어요
          </button>
        </Dialog>
      ) : null}
    </>
  );
}

/** SCENE 안에서 받는 신청. 관리하는 사람에게는 관리가 먼저라 보조 버튼이다 */
function InAppApply({ event: e, loggedIn, managing }: { event: EventDetail; loggedIn: boolean; managing: boolean }) {
  const cancel = useCancelApplication(e.eventId);
  const step = applyStep(e);
  if (step === 'ENDED' || step === 'EXTERNAL' || step === 'EXTERNAL_CLOSED' || step === 'NONE') return null;
  if (step === 'MINE') return <Mine event={e} cancel={cancel} />;
  if (step === 'OPEN') {
    return loggedIn ? (
      <Go className={managing ? 'secondary' : 'primary'} href={`/events/${e.eventId}/apply`}>
        {managing ? '나도 신청하기' : '신청하기'}
      </Go>
    ) : (
      <button className="primary" type="button" onClick={() => loginThenReturn(`/events/${e.eventId}`)}>
        로그인하고 신청하기
      </button>
    );
  }
  return managing ? null : (
    <button className="primary" type="button" disabled>
      {CLOSED_LABELS[step]}
    </button>
  );
}

/** 앱 밖에서 신청하는 행사와, 신청할 수 없게 된 행사. 신청할 곳이 여럿이면(종목마다 폼이 다름) 고르게 한다 */
function OutsideApply({ event: e, target, onLeave }: { event: EventDetail; target: ApplyTarget; onLeave: () => void }) {
  const [picking, setPicking] = useState(false);
  const [leaving, setLeaving] = useState<string>();
  const links = applyLinks(e);
  // 이미 신청했다고 표시했으면 다시 보기로 읽는다
  const label = e.appliedMark && target.label === '신청 폼으로 이동하기' ? '신청 폼 다시 보기' : e.appliedMark && target.label === '신청 사이트로 이동하기' ? '신청 사이트 다시 보기' : target.label;
  // 인스타 게시물은 신청 화면이 아니라 원본 공지라, 나가기 전에 알린다
  const button = (l: { label: string; url: string }, className: string, text: string) =>
    isInstagram(l.url) ? (
      <button
        key={l.label + l.url}
        className={className}
        type="button"
        onClick={() => {
          setPicking(false);
          setLeaving(l.url);
        }}
      >
        {text}
      </button>
    ) : (
      <Out
        key={l.label + l.url}
        className={className}
        href={l.url}
        onClick={() => {
          countLinkOpen(e.eventId);
          onLeave();
        }}
      >
        {text}
      </Out>
    );
  return (
    <>
      <div className="apply-row">
        <p>
          <b className={target.applied ? 'applied' : undefined}>{target.title}</b>
          <span>{target.note}</span>
        </p>
        {target.go === 'others' ? (
          <Go className="secondary" href={isClass(e.kinds) ? '/events?tab=class' : '/events'} how="navigate">
            {label}
          </Go>
        ) : target.go === 'pick' ? (
          <button className="primary" type="button" onClick={() => setPicking(true)}>
            {label}
          </button>
        ) : target.go === 'origin' ? (
          <Out className="primary" href={target.url}>
            {label}
          </Out>
        ) : (
          button({ label, url: target.url ?? '' }, 'primary', label)
        )}
      </div>
      {picking ? (
        <Dialog stack title={`어디에 ${applyWord(e)}할까요?`} onClose={() => setPicking(false)}>
          {links.map((l) => button(l, 'secondary', l.label))}
          <button className="textbtn" type="button" onClick={() => setPicking(false)}>
            닫기
          </button>
        </Dialog>
      ) : null}
      {leaving ? (
        <Dialog title="원본 공지로 이동할까요?" message={leaveNote(e)} onClose={() => setLeaving(undefined)}>
          <button className="secondary" type="button" onClick={() => setLeaving(undefined)}>
            돌아가기
          </button>
          <Out
            className="primary"
            href={leaving}
            onClick={() => {
              countLinkOpen(e.eventId);
              onLeave();
              setLeaving(undefined);
            }}
          >
            이동하기
          </Out>
        </Dialog>
      ) : null}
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
      <p className="mine">{`신청했어요${mine ? `, ${mine.name}` : ''}${closed ? ', 마감이 지나 취소할 수 없어요' : ''}`}</p>
      {closed ? null : (
        <button className="secondary" type="button" onClick={doCancel} disabled={cancel.isPending}>
          신청 취소하기
        </button>
      )}
      {cancelNote(apply.closesAt) ? <p className="apply-note">{cancelNote(apply.closesAt)}</p> : null}
    </>
  );
}
