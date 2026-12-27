import { useState, type ReactNode } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../api/errors';
import { useKnowsNewFields } from '../club/api';
import { Button, ChipGroup, ErrorText, Field, Label, Note } from '../ui/kit';
import { space } from '../ui/tokens';
import { PUBLIC_HINT } from '../reservation/codes';
import type { Item, ItemRequest } from './api';

const MODES = [
  { value: 'APPROVAL', label: '승인 필요' },
  { value: 'AUTO', label: '바로 예약' },
] as const;

/** 물품 추가 · 고치기 */
export function ItemForm({ clubId, current, busy, onSubmit, children }: {
  clubId: string;
  current?: Item;
  busy: boolean;
  onSubmit: (body: ItemRequest) => Promise<void>;
  /** 고치기 화면의 딸린 줄 (삭제) */
  children?: ReactNode;
}) {
  const [name, setName] = useState(current?.name ?? '');
  const [mode, setMode] = useState<ItemRequest['approvalMode']>(current?.approvalMode ?? 'APPROVAL');
  const [notice, setNotice] = useState(current?.notice ?? '');
  const [storage, setStorage] = useState(current?.storagePlace ?? '');
  const [pickup, setPickup] = useState(current?.pickupPlace ?? '');
  const [error, setError] = useState<unknown>();
  const knowsNew = useKnowsNewFields(clubId);
  const withPlaces = current ? current.storagePlace !== undefined : knowsNew;
  const field = (f: string) => (error instanceof ApiError ? error.fieldError(f) : undefined);

  const submit = async () => {
    setError(undefined);
    try {
      await onSubmit({ name: name.trim(), approvalMode: mode, notice: notice.trim() || undefined, places: withPlaces ? { storage: storage.trim() || undefined, pickup: pickup.trim() || undefined } : undefined });
    } catch (e) {
      setError(e);
    }
  };

  return (
    <View style={{ flex: 1, gap: space.md }}>
      <ScrollView style={{ flex: 1 }} contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }} keyboardShouldPersistTaps="handled">
        <Field label="물품 이름" value={name} onChangeText={setName} maxLength={30} placeholder="블루투스 스피커" error={field('name')} />
        <View style={{ gap: space.sm }}>
          <Label>승인 방식</Label>
          <ChipGroup options={MODES} selected={[mode]} onPick={setMode} />
        </View>
        <Field label="설명 (선택)" value={notice} onChangeText={setNotice} placeholder="쓸 때 주의할 점" maxLength={500} multiline error={field('notice')} />
        {withPlaces ? (
          <>
            <Field label="보관 장소 (선택)" value={storage} onChangeText={setStorage} placeholder="동아리방 캐비닛" maxLength={50} error={field('places.storage')} />
            <Field label="대여 장소 (선택)" value={pickup} onChangeText={setPickup} placeholder="학생회관 1층" hint={PUBLIC_HINT} maxLength={50} error={field('places.pickup')} />
          </>
        ) : null}
        <Note>{`${mode === 'AUTO' ? '신청하면 바로 확정돼요.' : '운영진이 승인해야 확정돼요.'} 같은 물품이 여러 개면 하나씩 추가해 주세요.`}</Note>
        {children}
        <ErrorText>{error && !(error instanceof ApiError && error.problem.errors?.length) ? messageOf(error) : undefined}</ErrorText>
      </ScrollView>
      <Button label={current ? '저장하기' : '물품 추가하기'} disabled={!name.trim()} busy={busy} onPress={submit} />
    </View>
  );
}
