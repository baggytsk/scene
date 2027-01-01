import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import * as Crypto from 'expo-crypto';
import { useState, type ReactNode } from 'react';
import { api } from '../api/client';
import { ApiError, messageOf } from '../api/errors';
import { unwrap } from '../club/api';
import { eventKeys } from '../event/api';
import { FIELDS, ambiguous, fileKey, groupOf, optional, parseImport, posterPlan, reasonOf, resultsOf, valueLabel, type Group, type ImportBatch, type ImportLine, type ImportRow, type PosterPlan, type Rejected, type ResultRow, type SheetMissing, type SheetResult } from '../event/importFile';
import { whenLabel } from '../event/when';
import { uploadPhoto } from '../photo';
import { dayLabel, eventLabel, seoulDate, todaySeoul } from '../reservation/seoul';
import { confirm, notify } from '../ui/kit';
import { AdminGate } from '../web/AdminGate';
import { Failed } from '../web/parts';

type Opened = { importId: string; /** 파일 이름. 시트에서 불러왔으면 없다 */ file?: string; rows: ImportRow[]; rejected: Rejected[]; lines: ImportLine[]; missing: SheetMissing[] };
type Poster = { photoId: string; md5?: string };

const GROUPS: { key: Group; title: string }[] = [
  { key: 'NEW', title: '새 행사' },
  { key: 'CHANGED', title: '바뀐 행사' },
  { key: 'OUT', title: '넣지 않는 행사' },
  { key: 'SAME', title: '그대로인 행사' },
];

/** 웹의 파일 고르기 창 */
function pickFiles(accept: string, multiple: boolean): Promise<File[]> {
  return new Promise((resolve) => {
    const input = document.createElement('input');
    input.type = 'file';
    input.accept = accept;
    input.multiple = multiple;
    input.onchange = () => resolve([...(input.files ?? [])]);
    input.oncancel = () => resolve([]);
    input.click();
  });
}

/** 시트의 등록 일시 · 등록 판단 · 메모에 적을 결과 파일 */
function saveResults(rows: ResultRow[]) {
  const url = URL.createObjectURL(new Blob([JSON.stringify({ rows }, null, 1)], { type: 'application/json' }));
  const link = document.createElement('a');
  link.href = url;
  link.download = `scene-import-result-${todaySeoul()}.json`;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

const checkRows = async (rows: ImportRow[]) => (!rows.length ? [] : (await unwrap(api.POST('/admin/events/import/check', { body: { events: rows.map((r) => r.event) } }))).lines);

/** 처음 고른 줄: 새 행사와 바뀐 행사. 앱에서 뺀 포스터만 있는 행사와 같은 이름의 포스터가 여럿인 행사는 사람이 고른다 */
const defaults = (rows: ImportRow[], lines: ImportLine[], planOf: (l: ImportLine) => PosterPlan) =>
  new Set(
    lines
      .filter((l) => {
        const plan = planOf(l);
        return ['NEW', 'CHANGED'].includes(groupOf(l, rows[l.index], plan)) && !(l.state === 'SAME' && plan === 'removed') && !ambiguous(plan, rows[l.index]);
      })
      .map((l) => l.index),
  );

const SKIPPED: Record<SheetResult['skipped'][number]['why'], string> = {
  NOT_FOUND: '시트에서 찾지 못했어요. 그사이 이름이나 날짜가 바뀌었는지 확인해 주세요',
  JUDGMENT_CHANGED: '그사이 등록 판단이 바뀌어 그대로 뒀어요',
  NOT_IN_APP: '앱에 없는 행사예요',
  MEMO_KEPT: '메모 칸에 링크나 서식이 있어 건드리지 않았어요',
};

/** 모은 행사 일괄 등록 (서비스 관리자, PC 웹). 시트를 다시 불러오면 새 행사와 바뀐 행사만 반영하고 결과를 시트에 적는다 */
export default function AdminImport() {
  return (
    <AdminGate title="행사 일괄 등록" current="/admin/import">
      <Import />
      <Batches />
    </AdminGate>
  );
}

function Import() {
  const queries = useQueryClient();
  const [opened, setOpened] = useState<Opened | null>(null);
  const [posters, setPosters] = useState<Map<string, File>>(new Map());
  const [selected, setSelected] = useState<Set<number>>(new Set());
  const [failed, setFailed] = useState<Map<number, string>>(new Map());
  // 올렸지만 등록에 실패한 포스터: 다시 할 때 또 올리지 않는다
  const [uploaded] = useState<Map<string, Poster>>(() => new Map());
  // 이번에 넣었거나 바꾼 행. 시트에 못 적고 다시 할 때도 남는다
  const [reflected] = useState<Set<number>>(() => new Set());
  const [written, setWritten] = useState<SheetResult>();
  const [byFile, setByFile] = useState(false);
  const [progress, setProgress] = useState<string>();
  const [error, setError] = useState<string>();

  const fileOf = (row: ImportRow, files = posters) => (row.poster ? files.get(fileKey(row.poster)) : undefined);
  const planIn = (rows: ImportRow[], files = posters) => (l: ImportLine) => posterPlan(l, rows[l.index], !!fileOf(rows[l.index], files));
  const show = async (next: Omit<Opened, 'importId' | 'lines'>) => {
    const lines = await checkRows(next.rows);
    setOpened({ ...next, importId: Crypto.randomUUID(), lines });
    setSelected(defaults(next.rows, lines, planIn(next.rows)));
    setFailed(new Map());
    setWritten(undefined);
    uploaded.clear();
    reflected.clear();
  };

  const openSheet = async () => {
    setError(undefined);
    setProgress('시트를 읽는 중이에요');
    try {
      const { events, rejected, missing } = await unwrap(api.GET('/admin/events/import/sheet'));
      await show({ rows: events, rejected, missing });
    } catch (e) {
      setOpened(null);
      setError(messageOf(e));
    } finally {
      setProgress(undefined);
    }
  };

  const openFile = async () => {
    const [file] = await pickFiles('.json,application/json', false);
    if (!file) return;
    setError(undefined);
    let rows: ImportRow[];
    let rejected: Rejected[];
    try {
      ({ rows, rejected } = parseImport(await file.text()));
    } catch {
      setError('등록 파일이 아니에요. 변환 명령이 만든 json 파일을 골라 주세요.');
      return;
    }
    setProgress('확인하는 중이에요');
    try {
      await show({ file: file.name, rows, rejected, missing: [] });
    } catch (e) {
      setError(messageOf(e));
    } finally {
      setProgress(undefined);
    }
  };

  const openPosters = async () => {
    const files = await pickFiles('image/jpeg,image/png', true);
    if (!files.length) return;
    const next = new Map(files.map((f) => [fileKey(f.name), f]));
    setPosters(next);
    // 포스터만 새로 붙는 행사도 고른다
    if (opened) {
      const adds = opened.lines.filter((l) => l.state === 'SAME' && planIn(opened.rows, next)(l) === 'put');
      setSelected((s) => new Set([...s, ...adds.map((l) => l.index)]));
    }
  };

  const upload = async (row: ImportRow): Promise<Poster | undefined> => {
    if (row.files) return row.files.length ? unwrap(api.POST('/admin/events/import/posters', { body: { fileId: row.files[0].fileId } })) : undefined;
    const file = fileOf(row);
    if (!file) return undefined;
    const uri = URL.createObjectURL(file);
    try {
      return { photoId: await uploadPhoto({ uri }, 'EVENT') };
    } finally {
      URL.revokeObjectURL(uri);
    }
  };

  /** '최신화 필요'인데 아직 반영한 것이 없다 */
  const waiting = (row: ImportRow) => !!row.stale && !reflected.has(row.row);

  /** 시트에 적고, 적힌 줄을 화면에도 표시한다 */
  const writeSheet = async (rows: ImportRow[], lines: ImportLine[], rejected: Rejected[], errors: Map<number, string>) => {
    const events = resultsOf(rows, lines, rejected, errors).map(({ row, title, date, eventId, reason }) => ({ title, date, eventId, reason: reason?.slice(0, 1000), reflected: reflected.has(row) }));
    if (!events.length) return rows;
    const result = await unwrap(api.POST('/admin/events/import/sheet/results', { body: { events } }));
    setWritten(result);
    const skipped = new Set(result.skipped.filter((s) => s.why !== 'MEMO_KEPT').map((s) => s.title));
    const inApp = new Set(lines.filter((l) => l.eventId && !errors.has(l.index) && !waiting(rows[l.index])).map((l) => l.index));
    return rows.map((r, i) => (inApp.has(i) && !skipped.has(r.event.title) ? { ...r, done: true, stale: false, written: true } : r));
  };

  const run = async (now: Opened) => {
    const { importId, rows, rejected, lines, file } = now;
    const planOf = planIn(rows);
    // 그대로인 행사는 확인한 날만 새로워진다
    const todo = lines.filter((l) => selected.has(l.index) || l.state === 'SAME');
    const errors = new Map<number, string>();
    let added = 0;
    let updated = 0;
    let filesLeft = 0;
    setError(undefined);
    for (const [n, line] of todo.entries()) {
      setProgress(`${n + 1} / ${todo.length} 넣는 중이에요. 창을 닫지 마세요.`);
      const row = rows[line.index];
      const plan = planOf(line);
      const key = String(line.index);
      try {
        const wants = selected.has(line.index) && (plan === 'put' || plan === 'replace' || (plan === 'removed' && line.state === 'SAME'));
        if (wants && !uploaded.has(key)) {
          const poster = await upload(row);
          if (poster) uploaded.set(key, poster);
        }
        const poster = wants ? uploaded.get(key) : undefined;
        const { outcome } = await unwrap(
          api.POST('/admin/events/import/rows', {
            body: {
              importId,
              eventId: line.eventId,
              version: line.version,
              takenDownOk: line.state === 'TAKEN_DOWN',
              posterMd5: poster?.md5,
              dropPoster: plan === 'drop' && selected.has(line.index),
              event: { ...row.event, posterIds: poster ? [poster.photoId] : [] },
            },
          }),
        );
        uploaded.delete(key);
        if (outcome === 'CREATED' || outcome === 'UPDATED') reflected.add(row.row);
        if (outcome === 'CREATED') added++;
        if (outcome === 'UPDATED') updated++;
      } catch (e) {
        if (e instanceof ApiError && e.code === 'PHOTO_FILES_REMAIN') {
          // 행사는 저장됐고 옛 포스터 파일만 남았다
          uploaded.delete(key);
          reflected.add(row.row);
          updated++;
          filesLeft++;
        } else {
          errors.set(line.index, messageOf(e));
        }
      }
    }
    setProgress(file ? '결과를 확인하는 중이에요' : '시트에 적는 중이에요');
    let problem: string | undefined;
    try {
      const fresh = await checkRows(rows);
      let shown = rows;
      if (file) {
        saveResults(resultsOf(rows, fresh, rejected, errors));
      } else {
        try {
          shown = await writeSheet(rows, fresh, rejected, errors);
        } catch (e) {
          problem = `앱에는 반영했지만 시트에 적지 못했어요. 다시 불러와 주세요. ${messageOf(e)}`;
        }
      }
      setOpened({ ...now, rows: shown, lines: fresh });
      // 실패한 줄만 남긴다
      setSelected(new Set([...defaults(rows, fresh, planOf)].filter((i) => errors.has(i))));
    } catch (e) {
      problem = messageOf(e);
    }
    setError(problem);
    setFailed(errors);
    setProgress(undefined);
    void queries.invalidateQueries({ queryKey: eventKeys.all });
    const next = file ? '내려받은 결과 파일로 시트를 고쳐 주세요.' : problem ? '시트에는 적지 못했어요.' : '시트에도 적었어요.';
    const rest = filesLeft ? ` 옛 포스터 파일 ${filesLeft}장은 새벽에 다시 지워요.` : '';
    const counts = added || updated ? `새 행사 ${added}건, 바뀐 행사 ${updated}건을 반영했어요. ` : '';
    notify(errors.size ? `${errors.size}건을 넣지 못했어요` : problem ? '끝까지 마치지 못했어요' : counts ? '모두 반영했어요' : '다 적었어요', `${counts}${next}${rest}`);
  };

  const toggle = (i: number) =>
    setSelected((s) => {
      const next = new Set(s);
      if (!next.delete(i)) next.add(i);
      return next;
    });

  const bare = opened ? opened.lines.filter((l) => selected.has(l.index) && planIn(opened.rows)(l) === 'none').length : 0;
  const same = opened ? opened.lines.filter((l) => waiting(opened.rows[l.index]) && groupOf(l, opened.rows[l.index], planIn(opened.rows)(l)) === 'SAME').map((l) => opened.rows[l.index].event.title) : [];
  const unwritten = opened && !opened.file ? opened.lines.filter((l) => l.eventId && !opened.rows[l.index].written && !waiting(opened.rows[l.index])).length : 0;
  const idle = unwritten ? '시트에 적기' : '확인한 날만 새로 적기';
  const start = async () => {
    if (!opened) return;
    const count = selected.size;
    const message = [
      count ? '바로 공개돼요.' : '',
      bare ? `${bare}건은 포스터 없이 들어가요.` : '',
      opened.file ? '' : '결과는 시트의 등록 판단, 등록 일시, 메모에 적어요.',
    ].filter(Boolean).join(' ');
    if (await confirm(count ? `${count}건을 반영할까요?` : `${idle.slice(0, -1)}을까요?`, message, count ? '반영하기' : '적기', 'primary')) await run(opened);
  };

  const planOf = opened && planIn(opened.rows);
  const groups = opened && planOf ? GROUPS.map((g) => ({ ...g, lines: opened.lines.filter((l) => groupOf(l, opened.rows[l.index], planOf(l)) === g.key) })).filter((g) => g.lines.length) : [];

  return (
    <>
      <div className="toolbar">
        <button className={opened ? 'secondary' : 'primary'} type="button" disabled={!!progress} onClick={() => void openSheet()}>
          {opened && !opened.file ? '시트 다시 불러오기' : '시트에서 불러오기'}
        </button>
        <button className="secondary" type="button" aria-expanded={byFile} disabled={!!progress} onClick={() => setByFile(!byFile)}>
          {byFile ? '파일로 넣기 닫기' : '파일로 넣기'}
        </button>
      </div>
      {byFile ? (
        <div className="menu-list">
          <button className="menu-row" type="button" disabled={!!progress} onClick={() => void openFile()}>
            <span className="menu-main"><b>1. 등록 파일</b></span>
            <span className="menu-side">{opened?.file ?? '고르기'}</span>
          </button>
          <button className="menu-row" type="button" disabled={!!progress} onClick={() => void openPosters()}>
            <span className="menu-main"><b>2. 포스터</b></span>
            <span className="menu-side">{posters.size ? `${posters.size}장` : '폴더의 파일을 모두 고르기'}</span>
          </button>
        </div>
      ) : null}
      <p className="hint" role="status">{progress}</p>
      {error ? <p className="err" role="alert">{error}</p> : null}
      {opened ? (
        <div className="stat-grid" style={{ marginTop: 16 }}>
          {GROUPS.map((g) => (
            <div key={g.key} className="stat-card">
              <small>{g.title}</small>
              <b>{`${groups.find((x) => x.key === g.key)?.lines.length ?? 0}건`}</b>
            </div>
          ))}
        </div>
      ) : null}
      {opened && planOf
        ? groups.map(({ key, title, lines }) => (
            <Block key={key} title={`${title} ${lines.length}`}>
              {key === 'SAME' ? (
                <p className="hint">{lines.map((l) => opened.rows[l.index].event.title).join(', ')}</p>
              ) : (
                <Table head={['반영', '시트', '행사', '확인할 것']}>
                  {lines.map((l) => (
                    <Line
                      key={l.index}
                      line={l}
                      row={opened.rows[l.index]}
                      plan={planOf(l)}
                      failed={failed.get(l.index)}
                      checked={selected.has(l.index)}
                      onToggle={progress || (key === 'OUT' && !optional(l)) ? undefined : () => toggle(l.index)}
                    />
                  ))}
                </Table>
              )}
            </Block>
          ))
        : null}
      {same.length ? <p className="hint">{`최신화 필요인데 시트와 앱이 같아요: ${same.join(', ')}. 시트를 고친 뒤 다시 불러와 주세요. 고칠 것이 없으면 시트에서 등록 완료로 바꿔 주세요.`}</p> : null}
      {opened?.rejected.length ? (
        <Block title={`시트에서 고칠 행사 ${opened.rejected.length}`} note={opened.file ? undefined : '시트에 적을 때 등록 예정이던 행사는 판단 대기로 바뀌어요. 고친 뒤 등록 예정으로 바꾸면 다시 불러올 수 있어요.'}>
          <Table head={['시트', '행사', '이유']}>
            {opened.rejected.map((r) => (
              <tr key={r.row}>
                <td className="num">{`${r.row}행`}</td>
                <td>{r.title}</td>
                <td>{r.reason}</td>
              </tr>
            ))}
          </Table>
        </Block>
      ) : null}
      {opened?.missing.length ? (
        <Missing items={opened.missing} disabled={!!progress} onDone={(id) => setOpened((o) => o && { ...o, missing: o.missing.filter((m) => m.eventId !== id) })} />
      ) : null}
      {written?.misplaced.length ? (
        <p className="err" role="alert">{`${written.misplaced.join(', ')}행에 잘못 적혔을 수 있어요. 구글 시트의 파일 → 버전 기록에서 확인해 주세요.`}</p>
      ) : null}
      {written?.skipped.length ? (
        <Block title={`시트에 적지 않은 행사 ${written.skipped.length}`}>
          <Table head={['행사', '이유']}>
            {written.skipped.map((s, i) => (
              <tr key={i}>
                <td>{s.title}</td>
                <td>{`${SKIPPED[s.why]}${s.reason ? ` (못 넣은 까닭: ${s.reason})` : ''}`}</td>
              </tr>
            ))}
          </Table>
        </Block>
      ) : null}
      {opened ? (
        <div className="section" style={{ display: 'grid', gap: 12 }}>
          {unwritten ? <p className="hint">{`앱에는 있지만 시트에 아직 안 적힌 행사가 ${unwritten}건 있어요. 아래 버튼을 누르면 적어요.`}</p> : null}
          <div className="toolbar">
            <button className="primary" type="button" disabled={!!progress} onClick={() => void start()}>
              {progress ?? (selected.size ? `${selected.size}건 반영하기` : idle)}
            </button>
            {opened.file ? (
              <button className="secondary" type="button" disabled={!!progress} onClick={() => saveResults(resultsOf(opened.rows, opened.lines, opened.rejected, failed))}>
                시트에 적을 결과 내려받기
              </button>
            ) : null}
          </div>
        </div>
      ) : null}
    </>
  );
}

function Block({ title, note, children }: { title: string; note?: string; children: ReactNode }) {
  return (
    <section className="section" style={{ marginTop: 32 }} aria-label={title}>
      <div className="section-head"><h2>{title}</h2></div>
      {note ? <p className="hint" style={{ marginBottom: 12 }}>{note}</p> : null}
      {children}
    </section>
  );
}

function Table({ head, children }: { head: string[]; children: ReactNode }) {
  return (
    <>
      <div className="table-wrap">
        <table>
          <thead>
            <tr>{head.map((h) => <th key={h} scope="col">{h}</th>)}</tr>
          </thead>
          <tbody>{children}</tbody>
        </table>
      </div>
      <p className="scroll-hint">옆으로 밀어 나머지 열을 볼 수 있어요.</p>
    </>
  );
}

/** 시트에서 빠졌지만 앱에 공개돼 있는 행사. 저절로 내리지 않고 하나씩 고른다 */
function Missing({ items, disabled, onDone }: { items: SheetMissing[]; disabled: boolean; onDone: (eventId: string) => void }) {
  const queries = useQueryClient();
  const [busy, setBusy] = useState(false);
  const act = async (item: SheetMissing, kind: 'cancel' | 'remove') => {
    const cancel = kind === 'cancel';
    if (!(await confirm(cancel ? '취소된 행사로 표시할까요?' : '행사를 내릴까요?', cancel ? `${item.title}\n앱에 취소된 행사로 보여요. 되돌릴 수 없어요.` : `${item.title}\n앱에서 사라지고 포스터 파일도 지워져요.`, cancel ? '취소로 표시' : '내리기', cancel ? 'primary' : 'danger'))) return;
    setBusy(true);
    const params = { params: { path: { eventId: item.eventId } } };
    try {
      await unwrap<unknown>(cancel ? api.POST('/events/{eventId}/cancel', params) : api.DELETE('/events/{eventId}', params));
      onDone(item.eventId);
    } catch (e) {
      // 행사는 내려갔고 포스터 파일만 남았다
      if (e instanceof ApiError && e.code === 'PHOTO_FILES_REMAIN') onDone(item.eventId);
      notify(cancel ? '취소로 표시하지 못했어요' : '행사를 내리는 중 문제가 있었어요', messageOf(e));
    } finally {
      setBusy(false);
      void queries.invalidateQueries({ queryKey: eventKeys.all });
    }
  };
  return (
    <Block title={`시트에서 빠진 행사 ${items.length}`} note="앱에는 아직 공개돼 있어요. 주최가 취소했으면 취소로 표시하고, 잘못 올렸거나 내려 달라는 요청이면 내려 주세요.">
      <Table head={['행사', '날짜', '시트', '처리']}>
        {items.map((m) => (
          <tr key={m.eventId}>
            <td>{m.title}</td>
            <td>{dayLabel(seoulDate(m.startsAt))}</td>
            <td>{m.judgment == null ? '시트에 없음' : m.judgment ? `등록 판단이 ${m.judgment}` : '등록 판단이 비어 있음'}</td>
            <td>
              <div className="btnrow">
                <button className="smallbtn" type="button" aria-label={`${m.title} 취소로 표시`} disabled={disabled || busy} onClick={() => void act(m, 'cancel')}>취소로 표시</button>
                <button className="smallbtn" type="button" aria-label={`${m.title} 내리기`} disabled={disabled || busy} onClick={() => void act(m, 'remove')}>내리기</button>
              </div>
            </td>
          </tr>
        ))}
      </Table>
    </Block>
  );
}

const PLANS: Partial<Record<PosterPlan, string>> = { put: '포스터가 새로 붙어요', replace: '포스터가 드라이브의 파일로 바뀌어요', drop: '시트에서 비워서 포스터가 빠져요' };

function Line({ line, row, plan, failed, checked, onToggle }: { line: ImportLine; row: ImportRow; plan: PosterPlan; failed?: string; checked: boolean; onToggle?: () => void }) {
  const { event } = row;
  const when = whenLabel({ ...event, source: event.source && { ...event.source, checkedOn: '' } });
  const sub = [line.state === 'NEW' && !row.done ? undefined : reasonOf(line), when, event.placeName].filter(Boolean).join(', ');
  const details = [
    ...line.errors.map((e) => `${FIELDS[e.field] ?? e.field}: ${e.reason}`),
    // 끝을 모르는 행사의 끝은 서버가 채운 값이라 보이지 않는다
    ...line.changes.filter((c) => c.field !== 'endsAt' || !event.source || event.source.timeKnown === 'FULL').map((c) => (c.before == null && c.after == null ? `${FIELDS[c.field] ?? c.field} 바뀜` : `${FIELDS[c.field] ?? c.field}: ${valueLabel(c.field, c.before)} → ${valueLabel(c.field, c.after)}`)),
    ...(line.eventId && onToggle && PLANS[plan] ? [PLANS[plan]] : []),
    ...(plan === 'removed' && onToggle ? [line.state === 'SAME' ? '앱에서 뺀 포스터예요. 고르면 다시 붙어요' : '앱에서 뺀 포스터는 붙이지 않아요'] : []),
    ...(ambiguous(plan, row) && onToggle
      ? [`이름이 같은 포스터가 ${row.files?.length}개예요. 드라이브에서 하나만 남겨 주세요. 그냥 고르면 최근 것을 써요`]
      : []),
    ...(line.state === 'ERROR' ? [] : (row.look ?? []).map((v) => `확인: ${v}`)),
    ...(onToggle && (plan === 'none' || (row.files && row.poster && !row.files.length)) ? [row.poster ? `포스터 파일이 없어요: ${row.poster}` : '포스터 이름이 없어요'] : []),
  ];
  return (
    <tr>
      <td>{onToggle || checked ? <input type="checkbox" style={{ width: 20, height: 20 }} aria-label={`${row.row}행 ${event.title} 반영`} checked={checked} disabled={!onToggle} onChange={onToggle} /> : null}</td>
      <td style={{ whiteSpace: 'nowrap' }}>{`${row.row}행`}</td>
      <td>
        <b>{event.title}</b>
        <p className="hint">{sub}</p>
      </td>
      <td>
        {details.map((d, i) => <p key={i} className="hint">{d}</p>)}
        {failed ? <p className="err">{failed}</p> : null}
      </td>
    </tr>
  );
}

/** 넣은 묶음 되돌리기 */
function Batches() {
  const queries = useQueryClient();
  const batches = useQuery({ queryKey: [...eventKeys.all, 'imports'], queryFn: () => unwrap(api.GET('/admin/events/imports')) });
  const undo = useMutation({
    mutationFn: (importId: string) => unwrap<unknown>(api.DELETE('/admin/events/imports/{importId}', { params: { path: { importId } } })),
    onSettled: () => queries.invalidateQueries({ queryKey: eventKeys.all }),
  });
  const ask = async (b: ImportBatch) => {
    const reacted = b.reacted ? `댓글이나 좋아요가 붙은 행사가 ${b.reacted}건 있어요. ` : '';
    if (!(await confirm(`${b.left}건을 되돌릴까요?`, `${reacted}이때 새로 넣은 행사가 모두 내려가요. 바꾼 내용은 되돌아가지 않아요.`, '되돌리기', 'danger'))) return;
    try {
      await undo.mutateAsync(b.importId);
      notify('되돌렸어요', '시트를 다시 불러오면 넣지 않는 행사에서 골라 다시 넣을 수 있어요.');
    } catch (e) {
      notify('되돌리지 못했어요', messageOf(e));
    }
  };
  if (batches.isError) return <Failed error={batches.error} onRetry={() => void batches.refetch()} />;
  if (!batches.data?.items.length) return null;
  return (
    <Block title="넣은 기록">
      <Table head={['넣은 때', '새로 넣은 행사', '지금 남은 행사', '되돌리기']}>
        {batches.data.items.map((b) => (
          <tr key={b.importId}>
            <td>{eventLabel(b.createdAt)}</td>
            <td>{`${b.total}건`}</td>
            <td>{`${b.left}건`}</td>
            <td>
              <button className="smallbtn" type="button" aria-label={`${eventLabel(b.createdAt)}에 넣은 행사 되돌리기`} disabled={undo.isPending} onClick={() => void ask(b)}>되돌리기</button>
            </td>
          </tr>
        ))}
      </Table>
    </Block>
  );
}
