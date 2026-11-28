import { Role } from './user.model';

describe('Staff roles', () => {
  it('uses the roles returned by staff authentication', () => {
    expect(Role.ADMIN.toString()).toBe('ADMIN');
    expect(Role.RESPONDER.toString()).toBe('RESPONDER');
  });
});
