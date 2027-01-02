import type { components } from '../api/schema';

export type Region = components['schemas']['ClubPreview']['region'];
export type Genre = components['schemas']['ClubPreview']['genres'][number];
export type ClubType = components['schemas']['ClubPreview']['type'];
export type Permission = NonNullable<components['schemas']['MyMembership']['permissions']>[number];

/** 서버 코드 → 화면 이름. 행정구역 이름이 바뀌어도 코드는 그대로다 */
export const REGIONS: Record<Region, string> = {
  SEOUL: '서울',
  BUSAN: '부산',
  DAEGU: '대구',
  INCHEON: '인천',
  GWANGJU: '광주',
  DAEJEON: '대전',
  ULSAN: '울산',
  SEJONG: '세종',
  GYEONGGI: '경기',
  GANGWON: '강원',
  CHUNGBUK: '충북',
  CHUNGNAM: '충남',
  JEONBUK: '전북',
  JEONNAM: '전남',
  GYEONGBUK: '경북',
  GYEONGNAM: '경남',
  JEJU: '제주',
};

export const GENRES: Record<Genre, string> = {
  HIPHOP: '힙합',
  BREAKING: '브레이킹',
  LOCKING: '락킹',
  WAACKING: '왁킹',
  HOUSE: '하우스',
  POPPING: '팝핑',
  KRUMP: '크럼프',
  VOGUING: '보깅',
  CHOREOGRAPHY: '코레오그래피',
  GIRLS_HIPHOP: '걸스힙합',
  DANCEHALL: '댄스홀',
  SOUL: '소울',
  TUTTING: '텃팅',
  AFRO: '아프로',
  ALL: '올장르',
};

const CLUB_TYPES: Record<ClubType, string> = { CLUB: '동아리', CREW: '크루' };
export const clubType = (c: { type: ClubType }) => CLUB_TYPES[c.type];

/** 이름 아래 한 줄: 학교가 있으면 학교, 없으면 구분 */
export const clubPlace = (c: { type: ClubType; school?: { name: string } }) => c.school?.name ?? clubType(c);

export type Day = components['schemas']['PracticeTime']['day'];
/** 월요일부터 */
export const DAYS: Record<Day, string> = { MONDAY: '월', TUESDAY: '화', WEDNESDAY: '수', THURSDAY: '목', FRIDAY: '금', SATURDAY: '토', SUNDAY: '일' };
export const dayCodes = Object.keys(DAYS) as Day[];

export const PERMISSIONS: Record<Permission, string> = {
  POST_WRITE: '글쓰기',
  RESERVATION_CREATE: '예약하기',
  NOTICE_MANAGE: '공지 작성',
  POST_MANAGE: '게시글 관리',
  RESERVATION_APPROVE: '예약 승인',
  RESOURCE_MANAGE: '공간 관리',
  ITEM_MANAGE: '물품 관리',
  MEMBER_MANAGE: '부원, 역할 관리',
  CLUB_MANAGE: '동아리 정보, 행사',
};

/** 행사 필터의 지역 묶음 (S-28). 도는 남북을 합친다 */
export const AREAS = {
  SEOUL: { label: '서울', regions: ['SEOUL'] },
  GYEONGGI: { label: '경기', regions: ['GYEONGGI'] },
  INCHEON: { label: '인천', regions: ['INCHEON'] },
  BUSAN: { label: '부산', regions: ['BUSAN'] },
  DAEGU: { label: '대구', regions: ['DAEGU'] },
  GWANGJU: { label: '광주', regions: ['GWANGJU'] },
  DAEJEON: { label: '대전', regions: ['DAEJEON'] },
  ULSAN: { label: '울산', regions: ['ULSAN'] },
  SEJONG: { label: '세종', regions: ['SEJONG'] },
  GANGWON: { label: '강원', regions: ['GANGWON'] },
  CHUNGCHEONG: { label: '충청', regions: ['CHUNGBUK', 'CHUNGNAM'] },
  JEOLLA: { label: '전라', regions: ['JEONBUK', 'JEONNAM'] },
  GYEONGSANG: { label: '경상', regions: ['GYEONGBUK', 'GYEONGNAM'] },
  JEJU: { label: '제주', regions: ['JEJU'] },
} satisfies Record<string, { label: string; regions: Region[] }>;
export type Area = keyof typeof AREAS;
export const areaCodes = Object.keys(AREAS) as Area[];
export const AREA_OPTIONS = areaCodes.map((value) => ({ value, label: AREAS[value].label }));

export const regionCodes = Object.keys(REGIONS) as Region[];
export const genreCodes = Object.keys(GENRES) as Genre[];
/** 크루와 회원이 고르는 장르. 올장르는 행사만 고른다 */
const clubGenreCodes = genreCodes.filter((g) => g !== 'ALL');
/** 동아리와 크루의 장르 이름. 동아리는 늘 올장르다. 앞 서버에는 allGenres가 없다 */
export const clubGenreLabels = (c: { genres: Genre[]; allGenres?: boolean }) => (c.allGenres ? [GENRES.ALL] : c.genres.map((g) => GENRES[g]));
/** 장르로 찾았을 때 뒤에 모으는 묶음의 이름 */
export const ALL_GENRE_CLUBS = '올장르 동아리';
export const permissionCodes = Object.keys(PERMISSIONS) as Permission[];
export const MEMBER_PERMISSIONS: readonly Permission[] = ['POST_WRITE', 'RESERVATION_CREATE'];
/** 가입하면 받는 역할에는 새로 넣을 수 없다 (서버가 다시 막는다) */
export const OPERATION_PERMISSIONS = permissionCodes.filter((p) => !MEMBER_PERMISSIONS.includes(p));

/** 고르기 줄(PickRow)에 넣는 모양 */
export const REGION_OPTIONS = regionCodes.map((value) => ({ value, label: REGIONS[value] }));
/** 부원 모집. 동아리 만들기와 동아리 정보에서 고른다 */
export const RECRUITING = [
  { value: 'ON', label: '모집 중' },
  { value: 'OFF', label: '모집 안 함' },
] as const;
export const GENRE_OPTIONS = clubGenreCodes.map((value) => ({ value, label: GENRES[value] }));
export const EVENT_GENRE_OPTIONS = genreCodes.map((value) => ({ value, label: GENRES[value] }));
