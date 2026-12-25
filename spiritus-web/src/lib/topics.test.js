// node --test src/lib/ — логика тем форума (#578).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { canManageTopic, canPostInTopic, topicIdForSend, topicQuery } from './topics.js';

const general = { id: 'g', general: true, createdBy: 'o' };
const mine = { id: 't1', createdBy: 'me', closed: true };
const other = { id: 't2', createdBy: 'x' };

test('General не правится', () => {
  assert.equal(canManageTopic(general, 'OWNER', 'o'), false);
});
test('править: автор или админ', () => {
  assert.equal(canManageTopic(mine, 'MEMBER', 'me'), true);
  assert.equal(canManageTopic(other, 'MEMBER', 'me'), false);
  assert.equal(canManageTopic(other, 'ADMIN', 'me'), true);
});
test('закрытая тема: писать автор и админ', () => {
  assert.equal(canPostInTopic(mine, 'MEMBER', 'me'), true);
  assert.equal(canPostInTopic({ ...mine, createdBy: 'x' }, 'MEMBER', 'me'), false);
  assert.equal(canPostInTopic({ ...mine, createdBy: 'x' }, 'OWNER', 'me'), true);
  assert.equal(canPostInTopic(other, 'MEMBER', 'me'), true);
});
test('topicId для отправки и запроса', () => {
  assert.equal(topicIdForSend(general), undefined);
  assert.equal(topicIdForSend(other), 't2');
  assert.equal(topicQuery(general), '&topicId=g');
  assert.equal(topicQuery(null), '');
});
