import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Redirect } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { api } from '../../api/client';
import { messageOf } from '../../api/errors';
import { ME_KEY, useMe, type Me } from '../../auth/session';
import { unwrap } from '../../club/api';
import { GENRE_OPTIONS, type Genre } from '../../club/codes';
import { toggled } from '../../event/filter';
import { yearsSince } from '../../position';
import { todaySeoul } from '../../reservation/seoul';
import { Button, Chip, ChipGroup, Empty, ErrorText, Header, Loading, Note, PickRow, Screen, Section, Text, goBackOr } from '../../ui/kit';
import { useConfirmLeave } from '../../ui/leave';
import { color, space, type } from '../../ui/tokens';

/** 내 포지션: 전공 여부, 입부 연도, 장르. 프로필 수정과 행사 상세에서 온다 */
export default function MyPosition() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  // 앞 서버의 회원 정보에는 없다
  if (!me.data.position) {
    return (
      <Screen explore>
        <Header title="내 포지션" />
        <Empty title="지금은 고칠 수 없어요">잠시 뒤 다시 시도해 주세요.</Empty>
      </Screen>
    );
  }
  return <Form saved={me.data.position} />;
}

const MAJORS = [
  { value: 'no', label: '비전공' },
  { value: 'yes', label: '전공' },
  { value: 'none', label: '안 적음' },
] as const;
const NO_YEAR = 0;
const FIRST_YEAR = 1980;

const back = () => goBackOr('/me/profile');

function Form({ saved }: { saved: Me['position'] }) {
  const client = useQueryClient();
  const [major, setMajor] = useState(saved.danceMajor);
  const [year, setYear] = useState(saved.joinedYear);
  const [genres, setGenres] = useState<Genre[]>(saved.genres);
  const changed = major !== saved.danceMajor || year !== saved.joinedYear || genres.join() !== saved.genres.join();
  const leave = useConfirmLeave(changed);
  const thisYear = Number(todaySeoul().slice(0, 4));
  const years = [{ value: NO_YEAR, label: '안 적음' }, ...Array.from({ length: thisYear - FIRST_YEAR + 1 }, (_, i) => ({ value: thisYear - i, label: `${thisYear - i}년` }))];

  const save = useMutation({
    mutationFn: () => unwrap(api.PUT('/me/position', { body: { danceMajor: major, joinedYear: year, genres } })),
    onSuccess: () => Promise.all([client.invalidateQueries({ queryKey: ME_KEY }), client.invalidateQueries({ queryKey: ['club'] })]),
  });
  const submit = () => (changed ? save.mutate(undefined, { onSuccess: () => leave(back) }) : back());

  return (
    <Screen
      explore
      footer={
        <>
          <ErrorText>{save.error ? messageOf(save.error) : undefined}</ErrorText>
          <Button bar label="저장하고 돌아가기" onPress={submit} busy={save.isPending} />
        </>
      }
    >
      <Header title="내 포지션" onBack={back} />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ paddingBottom: space.xxl }}>
        <Section title="전공 여부" />
        <ChipGroup options={MAJORS} selected={[major == null ? 'none' : major ? 'yes' : 'no']} onPick={(v) => setMajor(v === 'none' ? undefined : v === 'yes')} />
        <View style={{ paddingTop: space.sm }}>
          <Note>고등학교나 대학에서 춤, 무용을 전공했거나 전공하고 있으면 전공이에요. 나만 볼 수 있어요.</Note>
        </View>
        <Section title="동아리 입부 연도" right={year ? <Text style={[type.caption, { color: color.sub }]}>{`${thisYear}년 기준 ${yearsSince(year)}년차`}</Text> : undefined} />
        <PickRow label="입부 연도" options={years} selected={[year ?? NO_YEAR]} onPick={(v) => setYear(v || undefined)} />
        <View style={{ paddingTop: space.sm }}>
          <Note>춤 동아리나 크루에 처음 들어간 해예요. 고등학교 동아리도 포함하고, 학원과 레슨은 빼요. 여러 곳이면 가장 이른 해를 골라 주세요. 나만 볼 수 있어요.</Note>
        </View>
        <Section title="내 장르" right={<Text style={[type.caption, { color: color.sub }]}>여러 개 고를 수 있어요</Text>} />
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', columnGap: space.sm, rowGap: 6 }}>
          {GENRE_OPTIONS.map((g) => (
            <Chip key={g.value} label={g.value === genres[0] ? `${g.label}, 주 장르` : g.label} on={genres.includes(g.value)} onPress={() => setGenres((list) => toggled(list, g.value))} />
          ))}
        </View>
        <View style={{ paddingTop: space.md }}>
          <Note>처음 고른 장르가 주 장르예요. 동아리 부원에게는 주 장르만 보여요.</Note>
        </View>
      </ScrollView>
    </Screen>
  );
}
