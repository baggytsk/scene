import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import * as Crypto from 'expo-crypto';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { api } from '../../api/client';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { isWeb } from '../../auth/tokens';
import { unwrap } from '../../club/api';
import { eventKeys } from '../../event/api';
import { FIELDS, fileKey, groupOf, optional, parseImport, reasonOf, resultsOf, valueLabel, type Group, type ImportBatch, type ImportLine, type ImportRow, type Rejected, type ResultRow } from '../../event/importFile';
import { whenLabel } from '../../event/when';
import { uploadPhoto } from '../../photo';
import { eventLabel, todaySeoul } from '../../reservation/seoul';
import { Button, Check, Empty, ErrorText, Header, InfoRow, Loading, Note, Screen, Section, Text, confirm, notify } from '../../ui/kit';
import { color, size, space, type } from '../../ui/tokens';

type Opened = { importId: string; name: string; rows: ImportRow[]; rejected: Rejected[]; lines: ImportLine[] };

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

const checkRows = async (rows: ImportRow[]) => (await unwrap(api.POST('/admin/events/import/check', { body: { events: rows.map((r) => r.event) } }))).lines;

/** 처음 고른 줄: 새 행사와 바뀐 행사 */
const defaults = (rows: ImportRow[], lines: ImportLine[], hasFile: (i: number) => boolean) =>
  new Set(lines.filter((l) => ['NEW', 'CHANGED'].includes(groupOf(l, rows[l.index], hasFile(l.index)))).map((l) => l.index));

/** 모은 행사 일괄 등록 (서비스 관리자, PC 웹). 매주 새로 만든 파일을 다시 넣으면 새 행사와 바뀐 행사만 반영한다 */
export default function ImportEvents() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  return (
    <Screen>
      <Header title="행사 일괄 등록" />
      {!me.data?.serviceAdmin ? (
        <Empty title="볼 수 없는 화면이에요" />
      ) : !isWeb ? (
        <Empty title="PC 웹에서 열어 주세요">등록 파일과 포스터 폴더를 골라야 해요.</Empty>
      ) : (
        <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          <Import />
          <Batches />
        </ScrollView>
      )}
    </Screen>
  );
}

function Import() {
  const queries = useQueryClient();
  const [opened, setOpened] = useState<Opened | null>(null);
  const [posters, setPosters] = useState<Map<string, File>>(new Map());
  const [selected, setSelected] = useState<Set<number>>(new Set());
  const [failed, setFailed] = useState<Map<number, string>>(new Map());
  // 올렸지만 등록에 실패한 포스터: 다시 할 때 또 올리지 않는다
  const [uploaded] = useState<Map<string, string>>(() => new Map());
  const [progress, setProgress] = useState<string>();
  const [error, setError] = useState<string>();

  const fileOf = (row: ImportRow, files = posters) => (row.poster ? files.get(fileKey(row.poster)) : undefined);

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
      const lines = await checkRows(rows);
      setOpened({ importId: Crypto.randomUUID(), name: file.name, rows, rejected, lines });
      setSelected(defaults(rows, lines, (i) => !!fileOf(rows[i])));
      setFailed(new Map());
      uploaded.clear();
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
      const adds = opened.lines.filter((l) => l.state === 'SAME' && groupOf(l, opened.rows[l.index], !!fileOf(opened.rows[l.index], next)) === 'CHANGED');
      setSelected((s) => new Set([...s, ...adds.map((l) => l.index)]));
    }
  };

  const run = async ({ importId, rows, rejected, lines, name }: Opened) => {
    // 그대로인 행사는 확인한 날만 새로워진다
    const todo = lines.filter((l) => selected.has(l.index) || l.state === 'SAME');
    const errors = new Map<number, string>();
    let added = 0;
    let updated = 0;
    for (const [n, line] of todo.entries()) {
      setProgress(`${n + 1} / ${todo.length} 넣는 중이에요. 창을 닫지 마세요.`);
      const row = rows[line.index];
      const file = selected.has(line.index) && !line.hasPoster ? fileOf(row) : undefined;
      try {
        const key = String(line.index);
        if (file && !uploaded.has(key)) {
          const uri = URL.createObjectURL(file);
          try {
            uploaded.set(key, await uploadPhoto({ uri }, 'EVENT'));
          } finally {
            URL.revokeObjectURL(uri);
          }
        }
        const poster = file && uploaded.get(key);
        const { outcome } = await unwrap(
          api.POST('/admin/events/import/rows', {
            body: {
              importId,
              eventId: line.eventId,
              version: line.version,
              takenDownOk: line.state === 'TAKEN_DOWN',
              event: { ...row.event, posterIds: poster ? [poster] : [] },
            },
          }),
        );
        uploaded.delete(key);
        if (outcome === 'CREATED') added++;
        if (outcome === 'UPDATED') updated++;
      } catch (e) {
        errors.set(line.index, messageOf(e));
      }
    }
    setProgress('결과를 확인하는 중이에요');
    try {
      const fresh = await checkRows(rows);
      setOpened({ importId, rows, rejected, name, lines: fresh });
      saveResults(resultsOf(rows, fresh, rejected, errors));
      // 실패한 줄만 남긴다
      setSelected(new Set([...defaults(rows, fresh, (i) => !!fileOf(rows[i]))].filter((i) => errors.has(i))));
    } catch (e) {
      setError(messageOf(e));
    }
    setFailed(errors);
    setProgress(undefined);
    void queries.invalidateQueries({ queryKey: eventKeys.all });
    notify(errors.size ? `${errors.size}건을 넣지 못했어요` : '모두 반영했어요', `새 행사 ${added}건, 바뀐 행사 ${updated}건을 반영했어요. 내려받은 결과 파일로 시트를 고쳐 주세요.`);
  };

  const toggle = (i: number) =>
    setSelected((s) => {
      const next = new Set(s);
      if (!next.delete(i)) next.add(i);
      return next;
    });

  const lost = opened ? opened.rows.filter((r, i) => selected.has(i) && !opened.lines[i].hasPoster && !fileOf(r)).length : 0;
  const start = async () => {
    if (!opened) return;
    const count = selected.size;
    const message = lost ? `포스터를 찾지 못한 ${lost}건은 포스터 없이 들어가요.` : '바로 공개돼요.';
    if (await confirm(count ? `${count}건을 반영할까요?` : '확인한 날만 새로 적을까요?', message, '반영하기', 'primary')) await run(opened);
  };

  return (
    <>
      <View>
        <InfoRow label="1. 등록 파일" value={opened?.name ?? '고르기'} onPress={progress ? undefined : () => void openFile()} />
        <InfoRow label="2. 포스터" value={posters.size ? `${posters.size}장` : '폴더의 파일을 모두 고르기'} onPress={progress ? undefined : () => void openPosters()} />
      </View>
      <ErrorText>{error}</ErrorText>
      {opened
        ? GROUPS.map(({ key, title }) => {
            const lines = opened.lines.filter((l) => groupOf(l, opened.rows[l.index], !!fileOf(opened.rows[l.index])) === key);
            if (!lines.length) return null;
            return (
              <View key={key} style={{ gap: space.sm }}>
                <Section title={`${title} ${lines.length}`} />
                {key === 'SAME' ? (
                  <Note>{lines.map((l) => opened.rows[l.index].event.title).join(', ')}</Note>
                ) : (
                  lines.map((l) => (
                    <Line
                      key={l.index}
                      line={l}
                      row={opened.rows[l.index]}
                      posterFound={!!fileOf(opened.rows[l.index])}
                      failed={failed.get(l.index)}
                      checked={selected.has(l.index)}
                      onToggle={progress || (key === 'OUT' && !optional(l)) ? undefined : () => toggle(l.index)}
                    />
                  ))
                )}
              </View>
            );
          })
        : null}
      {opened?.rejected.length ? (
        <View style={{ gap: space.sm }}>
          <Section title={`시트에서 고칠 행사 ${opened.rejected.length}`} />
          {opened.rejected.map((r) => (
            <Note key={r.row}>{`${r.row}행 ${r.title}: ${r.reason}`}</Note>
          ))}
        </View>
      ) : null}
      {opened ? <InfoRow label="시트에 적을 결과 내려받기" onPress={progress ? undefined : () => saveResults(resultsOf(opened.rows, opened.lines, opened.rejected, failed))} /> : null}
      {opened || progress ? <Button label={progress ?? (selected.size ? `${selected.size}건 반영하기` : '확인한 날만 새로 적기')} onPress={() => void start()} disabled={!!progress || !opened} /> : null}
    </>
  );
}

function Line({ line, row, posterFound, failed, checked, onToggle }: { line: ImportLine; row: ImportRow; posterFound: boolean; failed?: string; checked: boolean; onToggle?: () => void }) {
  const { event } = row;
  const label = `${row.row}행 ${event.title}`;
  const when = whenLabel({ ...event, source: event.source && { ...event.source, checkedOn: '' } });
  const sub = [line.state === 'NEW' && !row.done ? undefined : reasonOf(line), when, event.placeName].filter(Boolean).join(', ');
  const details = [
    ...line.errors.map((e) => `${FIELDS[e.field] ?? e.field}: ${e.reason}`),
    // 끝을 모르는 행사의 끝은 서버가 채운 값이라 보이지 않는다
    ...line.changes.filter((c) => c.field !== 'endsAt' || !event.source || event.source.timeKnown === 'FULL').map((c) => `${FIELDS[c.field] ?? c.field}: ${valueLabel(c.field, c.before)} → ${valueLabel(c.field, c.after)}`),
    ...(line.state === 'SAME' ? ['포스터가 새로 붙어요'] : []),
    ...(line.state === 'ERROR' ? [] : (row.look ?? []).map((v) => `확인: ${v}`)),
    ...(!line.hasPoster && !posterFound && onToggle ? [row.poster ? `포스터 파일이 없어요: ${row.poster}` : '포스터 이름이 없어요'] : []),
  ];
  return (
    <View>
      {onToggle ? (
        <Check label={label} sub={sub} checked={checked} onToggle={onToggle} />
      ) : (
        <View style={{ paddingVertical: space.sm, gap: 2 }}>
          <Text style={type.menu}>{label}</Text>
          <Note>{sub}</Note>
        </View>
      )}
      {details.map((d, i) => (
        <Text key={i} style={[type.note, { color: color.sub, paddingLeft: onToggle ? size.check + space.lg : 0 }]}>
          {d}
        </Text>
      ))}
      <ErrorText>{failed}</ErrorText>
    </View>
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
    if (!(await confirm(`${b.left}건을 되돌릴까요?`, `${reacted}이때 새로 넣은 행사가 모두 내려가요. 바꾼 내용은 되돌아가지 않아요.`, '되돌리기'))) return;
    try {
      await undo.mutateAsync(b.importId);
      notify('되돌렸어요', '같은 파일을 다시 넣으면 새 행사로 들어가요.');
    } catch (e) {
      notify('되돌리지 못했어요', messageOf(e));
    }
  };
  if (batches.isError) return <ErrorText>{messageOf(batches.error)}</ErrorText>;
  if (!batches.data?.items.length) return null;
  return (
    <View>
      <Section title="넣은 기록" />
      {batches.data.items.map((b) => (
        <InfoRow key={b.importId} label={eventLabel(b.createdAt)} value={b.left === b.total ? `${b.total}건, 되돌리기` : `${b.total}건 중 ${b.left}건 남음, 되돌리기`} onPress={() => !undo.isPending && void ask(b)} />
      ))}
    </View>
  );
}
