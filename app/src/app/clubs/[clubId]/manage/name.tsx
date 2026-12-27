import { router } from 'expo-router';
import { useState } from 'react';
import { ScrollView } from 'react-native';
import { ApiError, changeableAtOf, messageOf } from '../../../../api/errors';
import { useRenameClub, type ClubPreview } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { useNameNotice } from '../../../../club/NameNotice';
import { addDays, monthDay, seoulDate, todaySeoul } from '../../../../reservation/seoul';
import { Button, Field, Note, confirm } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

const COOLDOWN_DAYS = 30;

/** 동아리 이름 바꾸기 (소유자만, 30일에 한 번) */
export default function RenameClub() {
  const { club } = useManaged();
  if (!club.data) return <ManageScreen title="이름 바꾸기" club={club} need="owner">{null}</ManageScreen>;
  return <Editor club={club} data={club.data} />;
}

function Editor({ club, data }: { club: ReturnType<typeof useManaged>['club']; data: ClubPreview }) {
  const [name, setName] = useState(data.name);
  const [error, setError] = useState<string>();
  const rename = useRenameClub(data.clubId);
  const { checking, taken, notice } = useNameNotice(name, data.school?.schoolId, data.clubId);
  const next = name.trim();

  /** 지금 바꾸면 다시 바꿀 수 있는 날 (서버와 같은 30일) */
  const again = monthDay(addDays(todaySeoul(), COOLDOWN_DAYS));

  const submit = async () => {
    setError(undefined);
    if (!(await confirm('동아리 이름을 바꿀까요?', `새 이름: ${next}\n지금 바꾸면 ${again}부터 다시 바꿀 수 있어요. 부원에게 알림이 가요.`, '바꾸기', 'primary'))) return;
    try {
      await rename.mutateAsync(next);
      router.back();
    } catch (e) {
      const until = changeableAtOf(e);
      setError(until ? `${monthDay(seoulDate(until))}부터 다시 바꿀 수 있어요` : ((e instanceof ApiError ? e.fieldError('name') : undefined) ?? messageOf(e)));
    }
  };

  return (
    <ManageScreen title="이름 바꾸기" club={club} need="owner" footer={<Button label="바꾸기" onPress={submit} busy={rename.isPending} disabled={next.length < 2 || next === data.name || checking || taken} />}>
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }}>
        <Field label="이름" value={name} onChangeText={setName} error={error} placeholder="2~30자" maxLength={30} />
        {checking && next !== data.name ? <Note>쓸 수 있는 이름인지 확인하는 중이에요.</Note> : notice}
        <Note>이름은 30일에 한 번 바꿀 수 있어요. 전 이름으로 되돌리는 것도 한 번으로 세요.</Note>
      </ScrollView>
    </ManageScreen>
  );
}
