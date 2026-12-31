import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Redirect } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { api } from '../../api/client';
import { messageOf } from '../../api/errors';
import { ME_KEY, useMe, type Me } from '../../auth/session';
import { unwrap } from '../../club/api';
import { GENRE_OPTIONS, type Genre } from '../../club/codes';
import { yearsSince } from '../../position';
import { todaySeoul } from '../../reservation/seoul';
import { Button, Chip, ChipGroup, Empty, ErrorState, ErrorText, Header, InfoRow, Loading, Note, Screen, Section, Sheet, Text, goBackOr } from '../../ui/kit';
import { useConfirmLeave } from '../../ui/leave';
import { color, space, type } from '../../ui/tokens';
import { ProfileShell, useWebWide } from '../../me/ProfileShell';
import { isWeb } from '../../auth/tokens';

/** 내 포지션: 전공 여부, 입부 연도, 장르. 프로필 수정과 행사 상세에서 온다 */
export default function MyPosition() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data) {
    // 회원 정보를 읽지 못한 것과 로그인하지 않은 것은 다르다
    if (me.isError) {
      return (
        <ProfileShell><Screen wide={isWeb} explore>
          <Header title="내 포지션" onBack={back} />
          <ErrorState message={messageOf(me.error)} onRetry={() => void me.refetch()} />
        </Screen></ProfileShell>
      );
    }
    return <Redirect href="/login" />;
  }
  // 앞 서버의 회원 정보에는 없다
  if (!me.data.position) {
    return (
      <ProfileShell><Screen wide={isWeb} explore>
        <Header title="내 포지션" onBack={back} />
        <Empty title="지금은 고칠 수 없어요" action={<Button label="다시 시도" onPress={() => void me.refetch()} />}>
          잠시 뒤 다시 시도해 주세요.
        </Empty>
      </Screen></ProfileShell>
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
/** 주 장르 하나와 부 장르 둘. 서버도 막는다 */
const MAX_GENRES = 3;

const back = () => goBackOr('/me/profile');

function Form({ saved }: { saved: Me['position'] }) {
  const client = useQueryClient();
  const [major, setMajor] = useState(saved.danceMajor);
  const [year, setYear] = useState(saved.joinedYear);
  const [genres, setGenres] = useState<Genre[]>(saved.genres);
  const [yearOpen, setYearOpen] = useState(false);
  const wide = useWebWide();
  const changed = major !== saved.danceMajor || year !== saved.joinedYear || genres.join() !== saved.genres.join();
  const leave = useConfirmLeave(changed);
  const thisYear = Number(todaySeoul().slice(0, 4));
  // 최근 연도부터 보인다
  const years = [{ value: NO_YEAR, label: '안 적음' }, ...Array.from({ length: thisYear - FIRST_YEAR + 1 }, (_, i) => ({ value: thisYear - i, label: `${thisYear - i}년` }))];

  // 주 장르 하나와 부 장르 둘까지. 안 고른 장르는 뒤에 붙고, 고른 장르를 다시 누르면 주 장르(맨 앞)가 된다. 주 장르를 누르면 빼고 다음 장르가 올라간다
  const pickGenre = (genre: Genre) =>
    setGenres((list) => (list[0] === genre ? list.slice(1) : list.includes(genre) ? [genre, ...list.filter((g) => g !== genre)] : list.length < MAX_GENRES ? [...list, genre] : list));
  // 주 장르는 내 장르 목록의 맨 앞이다. 웹에서는 따로 골라 맨 앞으로 옮긴다
  const pickPrimary = (genre: Genre) => setGenres((list) => (list.includes(genre) ? [genre, ...list.filter((g) => g !== genre)] : list));

  const save = useMutation({
    mutationFn: () => unwrap(api.PUT('/me/position', { body: { danceMajor: major, joinedYear: year, genres } })),
    onSuccess: () => Promise.all([client.invalidateQueries({ queryKey: ME_KEY }), client.invalidateQueries({ queryKey: ['club'] })]),
  });
  const submit = () => (changed ? save.mutate(undefined, { onSuccess: () => leave(back) }) : back());

  return (
    <ProfileShell><Screen wide={isWeb}
      explore
      footer={
        <>
          <ErrorText>{save.error ? messageOf(save.error) : undefined}</ErrorText>
          <Button bar label={isWeb ? '내 포지션 저장하기' : '저장하고 돌아가기'} onPress={submit} busy={save.isPending} />
        </>
      }
    >
      <Header title="내 포지션" onBack={back} />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ paddingBottom: space.xxl }}>
        <View style={wide ? { flexDirection: 'row', alignItems: 'flex-start', gap: space.xxl } : undefined}>
          <View style={wide ? { flex: 1 } : undefined}>
        <Section title="전공 여부" />
        <View style={{ gap: space.md, paddingBottom: space.md }}>
          <Note>고등학교나 대학에서 춤, 무용을 전공했거나 전공하고 있으면 전공이에요. 나만 볼 수 있어요.</Note>
          <ChipGroup options={MAJORS} selected={[major == null ? 'none' : major ? 'yes' : 'no']} onPick={(v) => setMajor(v === 'none' ? undefined : v === 'yes')} />
        </View>
        <Section title="동아리 입부 연도" right={year ? <Text style={[type.caption, { color: color.sub }]}>{`${thisYear}년 기준 ${yearsSince(year)}년차`}</Text> : undefined} />
        <View style={{ gap: space.sm, paddingBottom: space.md }}>
          <Note>춤 동아리나 크루에 처음 들어간 해예요. 고등학교 동아리도 포함하고, 학원과 레슨은 빼요. 여러 곳이면 가장 이른 해를 골라 주세요. 나만 볼 수 있어요.</Note>
          <InfoRow label="입부 연도" value={year ? `${year}년` : '안 적음'} onPress={() => setYearOpen(true)} />
          {yearOpen ? (
            <Sheet pinned title="입부 연도" onClose={() => setYearOpen(false)}>
              <ScrollView style={{ flexGrow: 0, flexShrink: 1 }}>
                <ChipGroup
                  options={years}
                  selected={[year ?? NO_YEAR]}
                  onPick={(v) => {
                    setYear(v || undefined);
                    setYearOpen(false);
                  }}
                />
              </ScrollView>
            </Sheet>
          ) : null}
        </View>
          </View>
          <View style={wide ? { flex: 1 } : undefined}>
        <Section title="내 장르" right={<Text style={[type.caption, { color: color.sub }]}>{`${genres.length}/${MAX_GENRES}`}</Text>} />
        <Note>주 장르 하나와 부 장르 두 개까지 고를 수 있어요. 처음 고른 장르가 주 장르예요. 부 장르를 누르면 주 장르로 바뀌고, 주 장르를 누르면 빠져요. 동아리 부원에게는 주 장르만 보여요.</Note>
        <View style={{ paddingTop: space.md, flexDirection: 'row', flexWrap: 'wrap', columnGap: space.sm, rowGap: 6 }}>
          {GENRE_OPTIONS.map((g) => (
            <Chip
              key={g.value}
              label={g.label}
              name={g.value === genres[0] ? `${g.label}, 주 장르, 누르면 빼기` : genres.includes(g.value) ? `${g.label}, 누르면 주 장르로 바꾸기` : g.label}
              tag={g.value === genres[0] ? '주 장르' : undefined}
              disabled={genres.length >= MAX_GENRES && !genres.includes(g.value)}
              on={genres.includes(g.value)}
              onPress={() => pickGenre(g.value)}
            />
          ))}
        </View>
        {isWeb ? (
          <>
            <Section title="주 장르" right={<Text style={[type.caption, { color: color.sub }]}>내 장르 중에서 하나만 골라요</Text>} />
            {genres.length ? (
              <>
                <Note>동아리 부원에게는 주 장르만 보여요. 다른 장르를 주 장르로 하려면 내 장르에 먼저 추가해 주세요.</Note>
                <View style={{ paddingTop: space.md, flexDirection: 'row', flexWrap: 'wrap', columnGap: space.sm, rowGap: 6 }}>
                  {GENRE_OPTIONS.filter((g) => genres.includes(g.value)).map((g) => (
                    <Chip key={g.value} label={g.label} name={`${g.label}, 주 장르로 고르기`} tag={g.value === genres[0] ? '주 장르' : undefined} on={g.value === genres[0]} onPress={() => pickPrimary(g.value)} />
                  ))}
                </View>
              </>
            ) : (
              <Note>내 장르를 먼저 고르면 그중에서 주 장르를 고를 수 있어요.</Note>
            )}
          </>
        ) : null}
          </View>
        </View>
      </ScrollView>
    </Screen></ProfileShell>
  );
}
