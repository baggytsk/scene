import { useState } from 'react';
import { FlatList } from 'react-native';
import { ApiError, messageOf } from '../../../../api/errors';
import { usePostCategories, usePostCategoryActions, type PostCategory } from '../../../../board/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { ListLoading } from '../../../../ui/blocks';
import { Button, Empty, ErrorText, FAB_SPACE, Field, FloatingButton, Note, Row, Sheet, afterSheet, confirm } from '../../../../ui/kit';

const LIMIT = 5;

/** 게시판 카테고리. 공지와 일반은 늘 있고, 동아리가 5개까지 더한다 */
export default function ManageCategories() {
  const { clubId, club, perms } = useManaged();
  const list = usePostCategories(clubId, perms.has('CLUB_MANAGE'));
  const { save, remove } = usePostCategoryActions(clubId);
  const [editing, setEditing] = useState<PostCategory | 'new' | null>(null);
  const items = list.data?.items ?? [];

  const askRemove = (c: PostCategory) => {
    setEditing(null);
    afterSheet(async () => {
      if (await confirm(`'${c.name}' 카테고리를 지울까요?`, '이 카테고리의 글은 지워지지 않고 일반으로 옮겨져요. 되돌릴 수 없어요.', '지우기', 'danger')) {
        remove.mutate(c.categoryId);
      }
    });
  };

  return (
    <ManageScreen title="게시판 카테고리" club={club} need="CLUB_MANAGE">
      <Note>공지와 일반은 늘 있어요. 동아리에 맞는 카테고리를 {LIMIT}개까지 더할 수 있어요.</Note>
      <ErrorText>{list.error ? messageOf(list.error) : remove.error ? messageOf(remove.error) : undefined}</ErrorText>
      <FlatList
        data={items}
        keyExtractor={(c) => c.categoryId}
        renderItem={({ item }) => <Row title={item.name} onPress={() => setEditing(item)} />}
        ListEmptyComponent={list.isPending ? <ListLoading what="카테고리를" /> : list.data ? <Empty title="아직 더한 카테고리가 없어요">연습, 모집처럼 자주 올리는 글을 나눠 보세요.</Empty> : undefined}
        contentContainerStyle={{ paddingBottom: FAB_SPACE }}
      />
      {list.data && items.length < LIMIT ? <FloatingButton label="카테고리 추가" onPress={() => setEditing('new')} /> : null}
      {editing ? (
        <CategorySheet
          current={editing === 'new' ? undefined : editing}
          onSave={(name) => save.mutateAsync({ categoryId: editing === 'new' ? undefined : editing.categoryId, name })}
          onRemove={editing === 'new' ? undefined : () => askRemove(editing)}
          onClose={() => setEditing(null)}
        />
      ) : null}
    </ManageScreen>
  );
}

function CategorySheet({ current, onSave, onRemove, onClose }: { current?: PostCategory; onSave: (name: string) => Promise<unknown>; onRemove?: () => void; onClose: () => void }) {
  const [name, setName] = useState(current?.name ?? '');
  const [error, setError] = useState<unknown>();
  const [busy, setBusy] = useState(false);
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
        onChangeText={setName}
        maxLength={10}
        placeholder="연습"
        error={error ? ((error instanceof ApiError ? error.fieldError('name') : undefined) ?? messageOf(error)) : undefined}
      />
      <Button label={current ? '저장하기' : '추가하기'} onPress={submit} busy={busy} disabled={!name.trim()} />
      {onRemove ? <Button variant="plain" label="카테고리 지우기" onPress={onRemove} /> : null}
    </Sheet>
  );
}
