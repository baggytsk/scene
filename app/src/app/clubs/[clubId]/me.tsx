import { router, useLocalSearchParams } from 'expo-router';
import { useRef, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../api/errors';
import { useMe } from '../../../auth/session';
import { useClub, useMembers, useSetCohort, useUpdateMyClubProfile } from '../../../club/api';
import { ClubRow } from '../../../club/ClubRow';
import { CohortField } from '../../../club/CohortField';
import { roleOf } from '../../../club/members';
import { pickPhoto, uploadPhoto, type PickedPhoto } from '../../../photo';
import { PhotoCircle } from '../../../PhotoCircle';
import { Button, Empty, ErrorState, ErrorText, Field, Header, Loading, Note, Screen } from '../../../ui/kit';
import { useFormScroll } from '../../../ui/keyboard';
import { useConfirmLeave } from '../../../ui/leave';
import { space } from '../../../ui/tokens';

/** 사진: 그대로 · 새로 고름 · 뺌 */
type Photo = { kind: 'keep' } | { kind: 'new'; photo: PickedPhoto } | { kind: 'none' };

/** 내 동아리 프로필. 빈칸이면 내 전역 닉네임 · 소개 · 사진이 쓰인다 (지금 값은 동아리 칸 그대로를 미리보기에서 받는다) */
export default function MyClubProfile() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const club = useClub(clubId);
  const save = useUpdateMyClubProfile(clubId);
  const members = useMembers(clubId);
  const saveCohort = useSetCohort(clubId);
  /** 고치기 전에는 없음 */
  const [cohort, setCohort] = useState<string>();
  const [typedNickname, setNickname] = useState<string>();
  const [typedBio, setBio] = useState<string>();
  const [photo, setPhoto] = useState<Photo>({ kind: 'keep' });
  /** 올렸는데 저장이 실패하면 다시 누를 때 또 올리지 않는다 */
  const uploaded = useRef<{ uri: string; photoId: string }>(undefined);
  const [busy, setBusy] = useState(false);
  const scroll = useFormScroll();
  const [errors, setErrors] = useState<{ nickname?: string; bio?: string; form?: string }>({});

  const my = club.data?.myMembership;
  const nickname = typedNickname ?? my?.nickname ?? '';
  const bio = typedBio ?? my?.bio ?? '';

  const myCohort = String(members.data?.items?.find((m) => m.userId === me.data?.publicId)?.cohort ?? '');

  const dirty =
    (typedNickname !== undefined && typedNickname !== (my?.nickname ?? '')) ||
    (typedBio !== undefined && typedBio !== (my?.bio ?? '')) ||
    (cohort !== undefined && cohort !== myCohort) ||
    photo.kind !== 'keep';
  const leave = useConfirmLeave(dirty && !busy);

  // 부원 목록은 기수 칸에만 쓴다. 못 읽어도 프로필 전체를 막지 않는다
  if (club.isPending || me.isPending) {
    return <Loading />;
  }
  // 지금 값을 모르는 채로 저장하면 적어 둔 것이 지워진다
  if (!club.data) {
    return (
      <Screen narrow>
        <Header title="동아리 프로필" />
        <ErrorState message={club.error ? messageOf(club.error) : undefined} onRetry={() => void club.refetch()} />
      </Screen>
    );
  }
  if (!me.data) {
    return (
      <Screen narrow>
        <Header title="동아리 프로필" />
        {me.isError ? (
          <ErrorState message={messageOf(me.error)} onRetry={() => void me.refetch()} />
        ) : (
          <Empty title="로그인이 필요해요">로그인한 뒤 동아리 프로필을 고칠 수 있어요.</Empty>
        )}
      </Screen>
    );
  }
  if (!my) {
    return (
      <Screen narrow>
        <Header title="동아리 프로필" />
        <Empty title="동아리 부원이 아니에요">이 동아리 부원만 동아리 프로필을 고칠 수 있어요.</Empty>
      </Screen>
    );
  }
  if (my.status && my.status !== 'ACTIVE') {
    return (
      <Screen narrow>
        <Header title="동아리 프로필" />
        <Empty title="아직 고칠 수 없어요">부원으로 활동할 수 있게 된 뒤 동아리 프로필을 고칠 수 있어요.</Empty>
      </Screen>
    );
  }

  const choosePhoto = async () => {
    try {
      const picked = await pickPhoto();
      if (picked) setPhoto({ kind: 'new', photo: picked });
    } catch {
      setErrors({ form: '사진을 불러오지 못했어요.' });
    }
  };

  const submit = async () => {
    setBusy(true);
    setErrors({});
    let profileSaved = false;
    try {
      if (photo.kind === 'new' && uploaded.current?.uri !== photo.photo.uri) {
        uploaded.current = { uri: photo.photo.uri, photoId: await uploadPhoto(photo.photo, 'MEMBER_PROFILE', clubId) };
      }
      await save.mutateAsync({
        nickname: nickname.trim() || undefined,
        bio: bio.trim() || undefined,
        photoId: photo.kind === 'new' ? uploaded.current?.photoId : undefined,
        removePhoto: photo.kind === 'none' || undefined,
      });
      profileSaved = true;
      if (cohort !== undefined && cohort !== myCohort) {
        await saveCohort.mutateAsync({ userId: me.data!.publicId, cohort: cohort ? Number(cohort) : undefined });
      }
      leave(() => router.back());
    } catch (e) {
      if (profileSaved) {
        // 프로필과 기수는 따로 저장된다. 된 것과 안 된 것을 나눠 알린다
        setErrors({ form: `동아리 프로필은 저장됐어요. 기수는 저장하지 못했어요. ${messageOf(e)}` });
      } else if (e instanceof ApiError && e.code === 'VALIDATION_FAILED' && e.problem.errors?.length) {
        setErrors({ nickname: e.fieldError('nickname'), bio: e.fieldError('bio') });
      } else {
        setErrors({ form: messageOf(e) });
      }
    } finally {
      setBusy(false);
    }
  };

  const clubPhoto = photo.kind === 'new' ? photo.photo.uri : photo.kind === 'keep' ? my?.profilePhotoThumbUrl : undefined;

  return (
    <Screen narrow
      footer={
        scroll.typing ? undefined : (
          <>
            <ErrorText>{errors.form}</ErrorText>
            <Button label="저장하기" onPress={submit} busy={busy} />
          </>
        )
      }
    >
      <Header title="동아리 프로필" />
      <ScrollView {...scroll.scrollProps} keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <ClubRow name={club.data.name} photo={club.data.coverPhoto?.thumbUrl} sub={roleOf(my)} />
        <PhotoCircle
          uri={clubPhoto ?? me.data?.profilePhoto?.thumbUrl}
          name={nickname.trim() || me.data?.nickname || ''}
          label="사진 변경"
          onPress={choosePhoto}
          removeLabel={photo.kind === 'new' ? '고른 사진 취소하기' : undefined}
          onRemove={photo.kind === 'new' ? () => setPhoto({ kind: 'keep' }) : clubPhoto ? () => setPhoto({ kind: 'none' }) : undefined}
        />
        <Field
          onFocus={scroll.onFocus}
          label="동아리 닉네임"
          value={nickname}
          onChangeText={setNickname}
          error={errors.nickname}
          maxLength={12}
          placeholder={me.data?.nickname}
          hint="예: 춤추는 하루"
        />
        {members.data ? (
          <CohortField value={cohort ?? myCohort} onChange={setCohort} onFocus={scroll.onFocus} hint="이 동아리 부원에게 보여요" />
        ) : members.isError ? (
          <View style={{ gap: space.sm }}>
            <ErrorText>{`기수를 불러오지 못했어요. ${messageOf(members.error)}`}</ErrorText>
            <Button small variant="secondary" label="기수 다시 불러오기" onPress={() => void members.refetch()} />
          </View>
        ) : (
          <Note>기수를 불러오는 중이에요.</Note>
        )}
        <Field onFocus={scroll.onFocus} label="동아리 한 줄 소개" value={bio} onChangeText={setBio} error={errors.bio} maxLength={30} placeholder={me.data?.bio} />
        <Note>이 동아리에서만 보여요. 비우면 내 프로필을 써요.</Note>
      </ScrollView>
    </Screen>
  );
}
