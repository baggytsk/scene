import { router } from 'expo-router';
import { useConfirmLeave } from '../ui/leave';
import { Icon } from '../web/Icon';
import { Page } from '../web/Page';

/** 웹 동아리 연결 (가입 3/3, 가입 직후 한 번) */
export default function ConnectClub() {
  const later = () => leave(() => router.dismissTo('/home'));
  const leave = useConfirmLeave(false, later);
  const find = () => leave(() => router.dismissTo('/club'));
  const create = () =>
    leave(() => {
      router.dismissTo('/home');
      router.push('/clubs/new');
    });
  return (
    <Page title="동아리 연결">
      <div className="form-col">
        <div className="auth-steps">
          <span>동아리 연결</span>
          <span>3 / 3</span>
        </div>
        <div className="page-head">
          <h1>가입한 동아리가 있나요?</h1>
          <p>나중에 해도 돼요.</p>
        </div>
        <div className="choice-list">
          <button className="choice-card" type="button" onClick={find}>
            <Icon name="search" />
            <span className="menu-main">
              <b>동아리 찾기</b>
              <span>이름, 학교로 검색</span>
            </span>
            <Icon name="next" size={18} />
          </button>
          <button className="choice-card" type="button" onClick={create}>
            <Icon name="plus" />
            <span className="menu-main">
              <b>동아리 만들기</b>
              <span>새 동아리를 등록해요</span>
            </span>
            <Icon name="next" size={18} />
          </button>
        </div>
        <div className="actions">
          <button className="secondary wide" type="button" onClick={later}>
            나중에 하기
          </button>
        </div>
      </div>
    </Page>
  );
}
