import { useEffect, useState, type ReactNode } from 'react';
import { REGIONS } from '../club/codes';
import type { EventDetail } from '../event/api';
import { isClass, priceNoteLabel } from '../event/codes';
import { useEventCreation } from '../event/creation';
import { applyWord } from '../event/detail';
import { areaOf, blocksOf, closingOf, contactOf, feeNote, hostsOf, lineupOf, originOf, pricesOf, seatsOf, viewingNote, type Block } from '../event/sections';
import { detailWhen } from '../event/when';
import { toast } from './dialog';
import { Go, Out } from './Go';
import { Icon } from './Icon';
import type { IconName } from '../ui/kit';

/** 행사 상세의 본문 (웹). 비어 있는 묶음은 그리지 않는다. 앱은 event/EventSections.tsx */
export function EventSections({ event: e }: { event: EventDetail }) {
  const prices = pricesOf(e);
  // 칸으로 나눈 가격이 없으면 원본에 적힌 글을 보인다. '만원'은 앱과 같게 원 단위로
  const priceNote = !prices.length && e.source?.priceNote ? priceNoteLabel(e.source.priceNote) : undefined;
  const lineup = lineupOf(e.lineup);
  const viewing = [feeNote(e), viewingNote(e)].filter(Boolean).join(' ');
  const contact = contactOf(e);
  // 포스터가 있으면 그 위의 '원본 공지'로 간다
  const origin = e.source?.url && e.posters.length ? undefined : originOf(e);
  return (
    <>
      <Blocks title="참가 자격" blocks={blocksOf(e.eligibility)} />
      {prices.length || priceNote ? (
        <Part title={isClass(e.kinds) ? '수강료' : '가격'} boxed>
          {priceNote ? <p className="prose">{priceNote}</p> : null}
          {prices.map((g, i) => (
            <div key={i} className="ev-group">
              {g.title ? <h3>{g.title}</h3> : null}
              {g.lines.map((l, n) => (
                <p key={n} className={g.title ? 'ev-line' : 'ev-line strong'}>
                  <span>{l.label}</span>
                  <b>{l.amount}</b>
                </p>
              ))}
            </div>
          ))}
          {viewing ? <p className="ev-note">{viewing}</p> : null}
        </Part>
      ) : null}
      {lineup.length ? (
        <Part title={isClass(e.kinds) ? '강사' : '라인업'}>
          <dl className="ev-rows">
            {lineup.map((c, i) => (
              <div key={i}>
                {c.label ? <dt>{c.label}</dt> : null}
                <dd className={c.label ? undefined : 'plain'}>
                  {c.names.map((n, k) => (
                    <span key={k}>
                      {n.name}
                      {n.team ? <small>{` (${n.team})`}</small> : null}
                    </span>
                  ))}
                </dd>
              </div>
            ))}
          </dl>
        </Part>
      ) : null}
      <Blocks title={isClass(e.kinds) ? '수업 소개' : e.source ? '사이드와 룰' : '행사 소개'} blocks={blocksOf(e.description)} />
      <Blocks title="안내" blocks={blocksOf(e.notes, true)} flat />
      <Part title="주최와 문의" boxed>
        {hostsOf(e).map((h, i) => (
          <div key={i} className="ev-host">
            <p>
              <b>{h.url ? <Out href={h.url}>{h.name}</Out> : h.clubId ? <Go href={`/clubs/${h.clubId}`}>{h.name}</Go> : h.name}</b>
              {h.account ? <span>{`@${h.account}`}</span> : null}
            </p>
            {h.account ? (
              <Out className="ev-dm" href={h.url} aria-label={`${h.name}에 DM으로 문의`}>
                DM으로 문의
              </Out>
            ) : null}
          </div>
        ))}
        {contact ? <p className="ev-contact prose">{`문의: ${contact}`}</p> : null}
      </Part>
      {origin ? (
        <Out className="ev-origin" href={origin}>
          {e.source ? '원본 공지 보기' : '인스타그램에서 보기'}
          <Icon name="next" size={16} />
        </Out>
      ) : null}
    </>
  );
}

/** 핵심 상자: 일시, 장소(누르면 주소 복사), 신청 마감 */
export function KeyBox({ event: e }: { event: EventDetail }) {
  const [copied, setCopied] = useState(false);
  useEffect(() => {
    if (!copied) return;
    const timer = setTimeout(() => setCopied(false), 1600);
    return () => clearTimeout(timer);
  }, [copied]);
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(e.address);
      setCopied(true);
    } catch {
      toast('주소를 복사하지 못했어요');
    }
  };
  const closing = closingOf(e);
  // SCENE 안에서 받는 신청은 행사 만들기를 켰을 때만 (파일럿에서는 꺼짐)
  const seats = useEventCreation().on ? seatsOf(e) : undefined;
  return (
    <div className="ev-key">
      <KeyRow icon="events" label="날짜와 시간" value={detailWhen(e)} />
      <button type="button" className="ev-key-row" onClick={() => void copy()} aria-label={`장소 ${e.placeName}, ${e.address}, 주소 복사`}>
        <KeyText icon="place" label="장소" value={`${areaOf(e, REGIONS[e.region])}, ${e.placeName}`} more={e.address} />
        <span className={copied ? 'ev-copy on' : 'ev-copy'} aria-live="polite">
          <Icon name={copied ? 'check' : 'copy'} size={15} />
          {copied ? '복사됨' : '복사'}
        </span>
      </button>
      {closing ? <KeyRow icon="clock" label={`${applyWord(e)} 마감`} value={closing.main} more={closing.more.join(', ')} /> : null}
      {seats ? (
        <Go className="ev-key-row" href={`/events/${e.eventId}/applicants`}>
          <KeyText icon="club" label="신청 현황" value={seats} />
          <Icon name="next" size={16} />
        </Go>
      ) : null}
    </div>
  );
}

type Key = { icon: IconName; label: string; value: string; more?: string };

const KeyRow = (row: Key) => (
  <div className="ev-key-row">
    <KeyText {...row} />
  </div>
);

function KeyText({ icon, label, value, more }: Key) {
  return (
    <>
      <Icon name={icon} size={20} />
      <span className="ev-key-text">
        <span>{label}</span>
        <b>{value}</b>
        {more ? <small>{more}</small> : null}
      </span>
    </>
  );
}

/** boxed면 묶음 전체가 회색 상자 하나 */
function Part({ title, boxed, children }: { title: string; boxed?: boolean; children: ReactNode }) {
  return (
    <section className="ev-part">
      <h2>{title}</h2>
      {boxed ? <div className="ev-box">{children}</div> : children}
    </section>
  );
}

/** 머리글이 있는 글은 묶음 상자로, flat이면 줄로 나눠서, 머리글이 없는 글은 문단으로 */
function Blocks({ title, blocks, flat }: { title: string; blocks: Block[]; flat?: boolean }) {
  if (!blocks.length) return null;
  const plain = blocks.length === 1 && !blocks[0].title;
  return (
    <Part title={title}>
      {blocks.map((b, i) => (
        <div key={i} className={plain ? undefined : flat ? 'ev-group' : 'ev-block'}>
          {b.title && b.title !== title ? <h3>{b.title}</h3> : null}
          {plain || flat ? (
            b.items.map((item, k) => (
              <p key={k} className="prose">
                {item}
              </p>
            ))
          ) : b.items.length ? (
            <ul>
              {b.items.map((item, k) => (
                <li key={k}>{item}</li>
              ))}
            </ul>
          ) : null}
          {b.rows.length ? (
            <dl className="ev-rows">
              {b.rows.map((r, k) => (
                <div key={k}>
                  <dt>{r.label}</dt>
                  <dd>{r.value}</dd>
                </div>
              ))}
            </dl>
          ) : null}
        </div>
      ))}
    </Part>
  );
}
