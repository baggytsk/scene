import { useState } from 'react';
import { View } from 'react-native';
import { ApiError, messageOf } from '../../../../api/errors';
import { usePostCategories, usePostCategoryActions, type PostCategory } from '../../../../board/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { ListLoading, MenuRow } from '../../../../ui/blocks';
import { Badge, Button, ErrorText, Field, Note, Row, Section, Sheet, SheetMenuRow, afterSheet, confirm } from '../../../../ui/kit';
import { DragList, DragScroll } from '../../../../ui/DragList';
import { space } from '../../../../ui/tokens';

const LIMIT = 5;
/** 화면이 이미 쓰는 이름 (서버와 같다) */
const BASIC = ['전체', '공지', '일반'];

/** 게시판 카테고리. 공지와 일반은 늘 있고, 동아리가 5개까지 더한다 */
export default function ManageCategories() {
  const { clubId, club, perms } = useManaged();
  const list = usePostCategories(clubId, perms.has('CLUB_MANAGE'));
  const { save, remove, reorder } = usePostCategoryActions(clubId);
  const [editing, setEditing] = useState<PostCategory | 'new' | null>(null);
  const items = list.data?.items ?? [];
  // 앞 서버의 응답에는 없다
  const canMove = list.data?.reorderable === true && items.length > 1;

  const askRemove = (c: PostCategory) => {
    setEditing(null);
    afterSheet(async () => {
      if (await confirm(`'${c.name}' 카테고리를 지울까요?`, '이 카테고리의 글은 지워지지 않고 일반으로 옮겨져요. 되돌릴 수 없어요.', '지우기', 'danger')) {
        remove.mutate(c.categoryId);
      }
    });
  };

  return (
    <ManageScreen form title="게시판 카테고리" club={club} need="CLUB_MANAGE">
      <Note>공지와 일반 말고 {LIMIT}개까지 더 만들 수 있어요.</Note>
      <ErrorText>{list.error ? messageOf(list.error) : (remove.error ?? reorder.error) ? messageOf(remove.error ?? reorder.error) : undefined}</ErrorText>
      {list.data ? (
        <DragScroll contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          <View>
            <Section title="기본 카테고리" />
            <Row title="공지" right={<Badge label="기본" />} />
            <Row title="일반" right={<Badge label="기본" />} />
          </View>
          <View>
            <Section title="직접 만든 카테고리" />
            <DragList
              items={items}
              keyOf={(c) => c.categoryId}
              nameOf={(c) => c.name}
              off={!canMove}
              onReorder={(next) => reorder.mutateAsync(next)}
              render={(c) => <Row plain right={null} title={c.name} lines={2} onPress={() => setEditing(c)} />}
            />
            {items.length ? null : <Note>연습, 모집처럼 자주 올리는 글을 나눠 보세요.</Note>}
            {items.length ? (
              <View style={{ paddingVertical: space.md }}>
                <Note>{canMove ? '오른쪽 손잡이를 끌면 순서를 바꿀 수 있어요.' : '두 개부터 순서를 바꿀 수 있어요.'}</Note>
              </View>
            ) : null}
            {items.length < LIMIT ? <MenuRow last icon="plus" title="카테고리 추가하기" onPress={() => setEditing('new')} /> : null}
          </View>
        </DragScroll>
      ) : list.isPending ? (
        <ListLoading what="카테고리를" />
      ) : null}
      {editing ? (
        <CategorySheet
          current={editing === 'new' ? undefined : editing}
          others={items.filter((c) => editing === 'new' || c.categoryId !== editing.categoryId).map((c) => c.name)}
          onSave={(name) => save.mutateAsync({ categoryId: editing === 'new' ? undefined : editing.categoryId, name })}
          onRemove={editing === 'new' ? undefined : () => askRemove(editing)}
          onClose={() => setEditing(null)}
        />
      ) : null}
    </ManageScreen>
  );
}

function CategorySheet({ current, others, onSave, onRemove, onClose }: { current?: PostCategory; others: string[]; onSave: (name: string) => Promise<unknown>; onRemove?: () => void; onClose: () => void }) {
  const [name, setName] = useState(current?.name ?? '');
  const [error, setError] = useState<unknown>();
  const [busy, setBusy] = useState(false);
  const typed = name.trim().normalize('NFC');
  const taken = BASIC.includes(typed) ? '기본으로 있는 이름이라 쓸 수 없어요' : others.some((o) => o.toLowerCase() === typed.toLowerCase()) ? '같은 이름의 카테고리가 있어요' : undefined;
  const submit = async () => {
    setError(undefined);
    setBusy(true);
    try {
      await onSave(name.trim());
      onClose();
    } catch (e) {
      setError(e);
      setBusy(false);
    }
  };
  return (
    <Sheet title={current ? '카테고리 고치기' : '카테고리 추가'} onClose={onClose}>
      <Field
        label="이름"
        value={name}
        onChangeText={(v) => {
          setName(v);
          setError(undefined);
        }}
        maxLength={10}
        placeholder="연습"
        error={taken ? taken : error ? ((error instanceof ApiError ? error.fieldError('name') : undefined) ?? messageOf(error)) : undefined}
      />
      <Button label={current ? '저장하기' : '추가하기'} onPress={submit} busy={busy} disabled={!typed || !!taken || typed === current?.name} />
      {onRemove ? <SheetMenuRow last danger label="카테고리 지우기" onPress={onRemove} /> : null}
    </Sheet>
  );
}
