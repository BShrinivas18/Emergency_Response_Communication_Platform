import { AuthService } from '../services/auth.service';
import { AuthInterceptor } from './auth.interceptor';

describe('AuthInterceptor', () => {
  it('should create an instance', () => {
    expect(new AuthInterceptor(jasmine.createSpyObj<AuthService>('auth', ['getToken', 'rejectSession']))).toBeTruthy();
  });
});
