import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { HttpClient, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting, HttpTestingController } from '@angular/common/http/testing';
import { MatDialog, MatDialogRef } from '@angular/material/dialog';
import { EmergencyService } from './core/services/emergency.service';
import { IncidentType, Incident } from './shared/models/incident.model';
import { Role } from './shared/models/user.model';
import { LandingComponent } from './modules/public/landing/landing.component';
import { ErssSimulatorComponent } from './modules/public/landing/erss-simulator.component';
import { provideRouter } from '@angular/router';
import { IncidentReportModalComponent } from './shared/components/incident-modal/incident-modal.component';
import { LocationService } from './core/services/location.service';
import { FormBuilder } from '@angular/forms';
import { Subject, of, throwError } from 'rxjs';
import { API_ORIGIN } from './core/api.config';
import { AuthInterceptor } from './core/interceptors/auth.interceptor';
import { HttpRequest, HttpResponse } from '@angular/common/http';
import { IncidentHistoryComponent } from './modules/responder/past-incidents/past-incidents.component';
import { ProfileHeaderComponent } from './modules/responder/profile-card/profile-card.component';
import { ResponderFormComponent } from './modules/admin/responder-management/responder-form/responder-form.component';

const incident: Incident = {incidentId: 0, type: IncidentType.SOS_REQUEST, status: 'NEW',
  victimName: '', victimContact: '', responderIds: [],
  incidentLocation: {latitude: 12, longitude: 77}, victimLocation: {latitude: 12, longitude: 77}};

describe('Incident audit dashboard', () => {
  it('shows recorded events in IST and filters by incident and stage', async () => {
    const {AuditComponent} = await import('./modules/admin/audit/audit.component');
    TestBed.configureTestingModule({imports: [AuditComponent], providers: [provideHttpClient(), provideHttpClientTesting()]});
    const fixture = TestBed.createComponent(AuditComponent);
    const http = TestBed.inject(HttpTestingController);
    const view: HTMLElement = fixture.nativeElement;
    fixture.detectChanges();
    http.expectOne(API_ORIGIN + '/audit/events').flush({
      stages: [{stage:'RESPONSE', label:'Field response', description:'Unit movements', count:1}],
      events: [{id:9, incidentId:7, occurredAt:'2026-12-12T00:00:00Z', stage:'RESPONSE', state:'ON_SCENE',
        actor:'demo-engine-01', origin:'RESPONDER', reason:'Training drill', previousState:'EN_ROUTE', slotId:2, responderId:1}],
      nextCursor:null
    });
    fixture.detectChanges();
    expect(view.textContent).toContain('On scene');
    expect(view.textContent).toContain('05:30:00');
    fixture.componentInstance.filter(7, 'RESPONSE');
    http.expectOne(req => req.params.get('incidentId') === '7' && req.params.get('stage') === 'RESPONSE')
      .flush({stages:[], events:[], nextCursor:null});
    fixture.detectChanges();
    expect(view.textContent).toContain('No recorded events');
    http.verify();
  });
});

describe('Incident board during a dispatch outage', () => {
  it('shows an accepted report while dispatch and notifications are offline', async () => {
    const {IncidentManagementComponent} = await import('./modules/admin/incident-management/incident-management.component');
    TestBed.configureTestingModule({imports:[IncidentManagementComponent], providers:[provideHttpClient(), provideHttpClientTesting()]});
    const fixture = TestBed.createComponent(IncidentManagementComponent);
    const http = TestBed.inject(HttpTestingController);
    const board = fixture.componentInstance.refresh();
    http.expectOne(API_ORIGIN + '/incidents/board').flush([{incidentId:52,type:'FIRE',timestamp:'2026-12-12T08:00:00',
      address:'Demo north gate',simulator:false,dispatchDelivery:'AWAITING_ACK'}]);
    for (const path of ['cases','alerts']) {
      http.expectOne(API_ORIGIN + '/responders/dispatch/'+path).flush(null, {status:503,statusText:'Unavailable'});
    }
    await board;
    expect(fixture.componentInstance.visible[0].address).toBe('Demo north gate');
    expect(fixture.componentInstance.rowStage(fixture.componentInstance.visible[0])).toBe('Awaiting dispatch confirmation');
    expect(fixture.componentInstance.boardWarning).toContain('Dispatch is unavailable');
    expect(fixture.componentInstance.detail).toBeUndefined();
    http.verify();
  });
});

describe('ERSS simulator', () => {
  it('keeps the real call option and retries the same fictional report until receipt', async () => {
    TestBed.configureTestingModule({
      imports: [ErssSimulatorComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])]
    });
    const fixture = TestBed.createComponent(ErssSimulatorComponent);
    const view: HTMLElement = fixture.nativeElement;
    const http = TestBed.inject(HttpTestingController);
    const url = `${API_ORIGIN}/incidents/erss-simulator`;
    fixture.detectChanges();
    expect(view.querySelector('a[href="tel:112"]')).not.toBeNull();

    const first = fixture.componentInstance.submit();
    const request = http.expectOne(url);
    expect(request.request.body.incidentLocation).toEqual({address: 'Training site, North Gate'});
    request.flush({}, {status: 503, statusText: 'Unavailable'});
    await first;
    fixture.detectChanges();
    expect(fixture.componentInstance.receipt).toBeUndefined();
    expect(view.textContent).toContain('Receipt could not be confirmed');

    const retry = fixture.componentInstance.submit();
    const repeated = http.expectOne(url);
    expect(repeated.request.body.requestId).toBe(request.request.body.requestId);
    repeated.flush({incidentId: 63, erssHandoff: {state: 'QUEUED', simulatorReference: null, acknowledgedAt: null}});
    await retry;
    fixture.detectChanges();
    expect(view.textContent).toContain('#63');
    expect(view.textContent).toContain('Queued for the simulator');
    expect(view.textContent).not.toContain('Simulator acknowledged');
    http.verify();
  });
});

describe('Stabilization: HTTP acknowledgement', () => {
  let service: EmergencyService;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({providers: [provideHttpClient(), provideHttpClientTesting(),
      {provide: MatDialog, useValue: {open: jasmine.createSpy()}}]});
    service = TestBed.inject(EmergencyService); http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());
  it('is cold and emits exactly one durable reference without victim details', () => {
    const result = service.reportIncident(incident); const next = jasmine.createSpy();
    http.expectNone(`${API_ORIGIN}/incidents/create`);
    result.subscribe(next);
    const request = http.expectOne(`${API_ORIGIN}/incidents/create`);
    expect(request.request.headers.get('Idempotency-Key')).toMatch(/^[a-f0-9-]{36}$/);
    expect(request.request.body.victimName).toBeNull(); expect(request.request.body.type).toBe('SOS_REQUEST');
    request.flush({...incident, incidentId: 42}, {status: 201, statusText: 'Created'});
    expect(next).toHaveBeenCalledTimes(1); expect(service.getcurrentIncidentId()).toBe(42);
  });
  it('propagates server failures without success', () => {
    const next = jasmine.createSpy(), error = jasmine.createSpy(); service.reportIncident(incident).subscribe({next,error});
    http.expectOne(`${API_ORIGIN}/incidents/create`).flush({}, {status: 500,statusText:'Failure'});
    expect(next).not.toHaveBeenCalled(); expect(error).toHaveBeenCalledTimes(1);
  });
  it('rejects a success body without a server reference', () => {
    const error = jasmine.createSpy(); service.reportIncident(incident).subscribe({error});
    http.expectOne(`${API_ORIGIN}/incidents/create`).flush(incident);
    expect(error).toHaveBeenCalled();
  });
  it('times out as unconfirmed', fakeAsync(() => {
    const error = jasmine.createSpy(); service.reportIncident(incident).subscribe({error});
    const request = http.expectOne(`${API_ORIGIN}/incidents/create`); tick(15001);
    expect(error).toHaveBeenCalled(); expect(request.cancelled).toBeTrue();
  }));
  it('maps Accident to TRAFFIC_ACCIDENT', () => {
    service.reportIncident({...incident,type:IncidentType.ACCIDENT}).subscribe();
    const request = http.expectOne(`${API_ORIGIN}/incidents/create`);
    expect(request.request.body.type).toBe('TRAFFIC_ACCIDENT'); request.flush({...incident,incidentId:1});
  });
});

describe('Stabilization: truthful SOS feedback', () => {
  let component: LandingComponent, dialog: any, service: any, location: any, response: Subject<Incident>;
  beforeEach(() => {
    response = new Subject(); dialog = {open:jasmine.createSpy()};
    service = {reportIncident:jasmine.createSpy().and.returnValue(response)};
    location = {getCurrentLocation: jasmine.createSpy().and.resolveTo({latitude:12,longitude:77})};
    component = new LandingComponent(dialog, location, service);
  });
  it('waits for receipt and prevents duplicate taps', async () => {
    const submission = component.sendSOSAlert(); await component.sendSOSAlert();
    expect(dialog.open).not.toHaveBeenCalled(); expect(service.reportIncident).toHaveBeenCalledTimes(1);
    response.next({...incident,incidentId:42}); await submission;
    expect(dialog.open.calls.mostRecent().args[1].data.incident.incidentId).toBe(42);
  });
  it('shows unconfirmed on network failure', async () => {
    const submission = component.sendSOSAlert(); await Promise.resolve(); response.error(new Error()); await submission;
    expect(dialog.open).not.toHaveBeenCalled(); expect(component.submissionError).toContain('not confirmed');
  });
  it('retries an unconfirmed SOS with its original key and GPS fix', async () => {
    service.reportIncident.and.returnValues(throwError(() => new Error()), of({...incident, incidentId: 42}));
    await component.sendSOSAlert();
    await component.sendSOSAlert();
    const [first, retry] = service.reportIncident.calls.allArgs();
    expect(first[0].requestKey).toBeTruthy();
    expect(retry[0]).toEqual(first[0]);
    expect(location.getCurrentLocation).toHaveBeenCalledTimes(1);
  });
  it('does not submit invented coordinates on GPS denial', async () => {
    location.getCurrentLocation.and.rejectWith(new Error()); await component.sendSOSAlert();
    expect(service.reportIncident).not.toHaveBeenCalled(); expect(component.submissionError).toContain('no report sent');
  });
});

describe('Stabilization: incident form', () => {
  it('submits a typed address and contact without coordinate inputs', async () => {
    const response = new Subject<Incident>();
    const service = {reportIncident: jasmine.createSpy().and.returnValue(response)};
    const ref = {disableClose: false};
    await TestBed.configureTestingModule({
      imports: [IncidentReportModalComponent],
      providers: [
        ...appConfig.providers,
        {provide: LocationService, useValue: {getCurrentLocation: () => Promise.resolve({latitude: 12, longitude: 77})}},
        {provide: EmergencyService, useValue: service},
        {provide: MatDialogRef, useValue: ref}
      ]
    }).compileComponents();
    const fixture = TestBed.createComponent(IncidentReportModalComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    const view: HTMLElement = fixture.nativeElement;
    const edit = (id: string, value: string) => {
      const field = view.querySelector<HTMLInputElement>('#' + id)!;
      field.value = value;
      field.dispatchEvent(new Event(field instanceof HTMLSelectElement ? 'change' : 'input'));
    };
    expect(view.querySelector('#latitude')).toBeNull();
    expect(view.querySelector('#longitude')).toBeNull();
    edit('incident-type', IncidentType.FIRE);
    edit('incident-address', 'Synthetic location');
    edit('victimContact', '+91 00000 00000');
    view.querySelector<HTMLButtonElement>('button[type=submit]')!.click();
    expect(service.reportIncident).toHaveBeenCalledOnceWith(jasmine.objectContaining({
      incidentLocation: {address: 'Synthetic location'},
      victimName: '', victimContact: '+91 00000 00000'
    }));
    expect(ref.disableClose).toBeTrue();
    expect(view.textContent).not.toContain('Report reference');
    response.next({...incident, incidentId: 42});
    response.complete();
    fixture.detectChanges();
    expect(view.textContent).toContain('#42');
    expect(view.querySelector('form')).toBeNull();
    expect(ref.disableClose).toBeFalse();
  });

  it('supports GPS denial, requires an address and retains inputs on failure', async () => {
    const response = new Subject<Incident>();
    const service = {reportIncident: jasmine.createSpy().and.returnValue(response)};
    const location = {getCurrentLocation: () => Promise.reject(new Error('Permission denied'))};
    const component = new IncidentReportModalComponent(new FormBuilder(), location as any, service as any, {} as any);
    await component.fillLocation();
    expect(component.locationMessage).toContain('address');
    component.incidentForm.patchValue({type: IncidentType.FIRE});
    component.onSubmit();
    expect(service.reportIncident).not.toHaveBeenCalled();
    component.incidentForm.patchValue({address: 'A landmark'});
    component.onSubmit();
    component.onSubmit();
    expect(service.reportIncident).toHaveBeenCalledTimes(1);
    response.error(new Error('network'));
    expect(component.receipt).toBeUndefined();
    expect(component.incidentForm.enabled).toBeTrue();
    expect(component.incidentForm.value.address).toBe('A landmark');
    expect(component.submissionError).toContain('could not confirm');
    const original = service.reportIncident.calls.first().args[0].requestKey;
    component.onSubmit();
    expect(service.reportIncident.calls.mostRecent().args[0].requestKey).toBe(original);
    component.incidentForm.patchValue({address: 'Different incident'});
    component.onSubmit();
    expect(service.reportIncident.calls.mostRecent().args[0].requestKey).not.toBe(original);
  });

  it('keeps a newly typed address when an older GPS request finishes', async () => {
    let resolveLocation!: (location: {latitude: number; longitude: number}) => void;
    const pending = new Promise<{latitude: number; longitude: number}>(resolve => resolveLocation = resolve);
    const location = {getCurrentLocation: () => pending};
    const component = new IncidentReportModalComponent(new FormBuilder(), location as any, {} as any, {} as any);
    const fetch = component.fillLocation();
    component.incidentForm.controls.address.setValue('Different scene');
    component.addressEdited();
    resolveLocation({latitude: 12, longitude: 77});
    await fetch;
    expect(component.point).toBeUndefined();
    expect(component.incidentForm.controls.address.value).toBe('Different scene');
  });
});
describe('Stabilization: credentials', () => {
  it('valid GPS does not depend on geocoding or Google Maps', async () => {
    const service = new LocationService({} as any);
    const geocode = spyOn(service,'getAddressFromCoordinates').and.rejectWith(new Error('unavailable'));
    spyOn(navigator.geolocation,'getCurrentPosition').and.callFake(success => success({coords:{latitude:12,longitude:77,accuracy:8}} as any));
    const location = await service.getCurrentLocation();
    expect(location.latitude).toBe(12); expect(location.longitude).toBe(77); expect(geocode).not.toHaveBeenCalled();
  });
  it('uses shared auth storage only for private same-origin requests', () => {
    const interceptor = new AuthInterceptor({getToken:()=> 'test-token'} as any);
    const next = {handle:jasmine.createSpy().and.returnValue(of(new HttpResponse()))};
    for (const url of [`${API_ORIGIN}/incidents/create`, 'https://outside.example/data']) {
      interceptor.intercept(new HttpRequest('POST',url,{}),next);
      expect(next.handle.calls.mostRecent().args[0].headers.has('Authorization')).toBeFalse();
    }
    interceptor.intercept(new HttpRequest('GET',`${API_ORIGIN}/responders/1`),next);
    expect(next.handle.calls.mostRecent().args[0].headers.get('Authorization')).toBe('Bearer test-token');
  });
});

describe('Stabilization: responder history', () => {
  it('admin profile editing preserves an existing assignment status', () => {
    const existing = {responderId:7,status:'ASSIGNED',incidentId:42,name:'staff',stationLocation:'Training station'} as any;
    const service = {updateResponder:jasmine.createSpy().and.returnValue(of(existing))};
    const component = new ResponderFormComponent({close:()=>{}} as any,service as any,existing);
    component.form.controls.name.setValue('Renamed engine');
    component.handleSubmit();
    expect(service.updateResponder.calls.mostRecent().args[1].name).toBe('Renamed engine');
    expect(service.updateResponder.calls.mostRecent().args[1].status).toBe('ASSIGNED');
  });
  it('saves a response point before creating the responder and accepts zero coordinates', () => {
    const point = new Subject<number>();
    const created = {responderId: 8, locationId: 91};
    const service = {
      saveResponsePoint: jasmine.createSpy().and.returnValue(point),
      createResponder: jasmine.createSpy().and.returnValue(of(created))
    };
    const dialog = {close: jasmine.createSpy()};
    const component = new ResponderFormComponent(dialog as any, service as any, null);
    component.form.patchValue({name:'Engine', stationLocation:'Training station', latitude:0});
    component.handleSubmit();
    expect(component.error).toContain('Enter both');
    expect(service.saveResponsePoint).not.toHaveBeenCalled();

    component.form.controls.longitude.setValue(77);
    component.handleSubmit();
    expect(service.saveResponsePoint).toHaveBeenCalledOnceWith(0, 77, 'Training station');
    expect(service.createResponder).not.toHaveBeenCalled();
    point.next(91);
    point.complete();
    expect(service.createResponder).toHaveBeenCalledWith(jasmine.objectContaining({locationId: 91}));
    expect(dialog.close).toHaveBeenCalledWith(created);
  });
  it('profile waits for persisted status and preserves previous status on failure', () => {
    const response = new Subject<any>(); const service = {updateStatus:jasmine.createSpy().and.returnValue(response)};
    const component = new ProfileHeaderComponent(service as any, {} as any);
    component.responder = {responderId:7,status:'AVAILABLE'} as any; component.status='AVAILABLE';
    component.setStatus('OFF_DUTY'); expect(component.status).toBe('AVAILABLE');
    response.error(new Error()); expect(component.status).toBe('AVAILABLE'); expect(component.statusError).toContain('not confirmed');
  });
  afterEach(() => sessionStorage.removeItem('responderId'));
  it('loads real events for signed-in responder', () => {
    sessionStorage.setItem('responderId','7'); const events = [{incidentId:42,eventType:'ASSIGNED'}];
    const http = {get:jasmine.createSpy().and.returnValue(of(events))};
    const component = new IncidentHistoryComponent(http as any); component.ngOnInit();
    expect(http.get).toHaveBeenCalledWith(`${API_ORIGIN}/responders/7/history`); expect(component.events.length).toBe(1);
  });
  it('shows unavailable instead of fabricated history', () => {
    sessionStorage.setItem('responderId','7');
    const component = new IncidentHistoryComponent({get:()=>throwError(()=>new Error())} as any);
    component.ngOnInit(); expect(component.events).toEqual([]); expect(component.message).toContain('could not');
  });
});

import { appConfig } from './app.config';

describe('Application runtime configuration', () => {
  it('renders the public page without Google Maps or external providers', async () => {
    await TestBed.configureTestingModule({
      imports: [LandingComponent],
      providers: [...appConfig.providers, provideHttpClientTesting(),
        {provide: LocationService, useValue: {
          requestLocationPermission: () => Promise.resolve(false),
          getCurrentLocation: () => Promise.reject(new Error('No location in test'))
        }}]
    }).compileComponents();
    const fixture = TestBed.createComponent(LandingComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(fixture.nativeElement.textContent).toContain('Emergency Response Platform');
    expect(fixture.nativeElement.textContent).toContain('Report an incident');
    expect(fixture.nativeElement.querySelector('google-map')).toBeNull();
    const http = TestBed.inject(HttpTestingController);
    TestBed.inject(EmergencyService).reportIncident(incident).subscribe();
    http.expectOne(`${API_ORIGIN}/incidents/create`).flush({...incident, incidentId: 9});
    http.verify();
    fixture.destroy();
  });
});

import { LoginComponent } from './modules/public/login/login.component';
import { AuthService } from './core/services/auth.service';
import { ResponderDashboardComponent } from './modules/responder/dashboard/dashboard.component';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { authGuard } from './core/auth-gaurd/auth.guard';

describe('Staff sign-in and session recovery', () => {
  let auth: AuthService;
  let http: HttpTestingController;
  let router: Router;

  // Use a UTF-8 claim to exercise JWT's URL-safe base64 alphabet.
  function browserToken(role: string, exp = Math.floor(Date.now() / 1000) + 60): string {
    const data = new TextEncoder().encode(JSON.stringify({ sub: 'staff-x🙂', role, exp }));
    return 'header.' + btoa(String.fromCharCode(...data))
      .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '') + '.signature';
  }

  function adminGuard(): boolean | UrlTree {
    const route = {data: {roles: ['ADMIN']}} as unknown as ActivatedRouteSnapshot;
    return TestBed.runInInjectionContext(() => authGuard(route, {} as RouterStateSnapshot)) as boolean | UrlTree;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({providers: [...appConfig.providers, provideHttpClientTesting()]});
    auth = TestBed.inject(AuthService);
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  afterEach(() => {
    http.verify();
    for (const key of ['jwt', 'username', 'userId', 'responderId']) sessionStorage.removeItem(key);
  });

  it('renders sign-in when an anonymous user opens the admin dashboard directly', async () => {
    const harness = await RouterTestingHarness.create('/admin/dashboard');
    expect(router.url).toBe('/login');
    expect(harness.routeNativeElement?.querySelector('#username')).toBeTruthy();
  });

  it('redirects expired or malformed sessions to sign-in and reserves access denied for valid wrong-role sessions', () => {
    sessionStorage.setItem('jwt', browserToken('ADMIN', Math.floor(Date.now() / 1000) - 1));
    expect(router.serializeUrl(adminGuard() as UrlTree)).toBe('/login');
    sessionStorage.setItem('jwt', 'malformed');
    expect(router.serializeUrl(adminGuard() as UrlTree)).toBe('/login');
    sessionStorage.setItem('jwt', browserToken('RESPONDER'));
    expect(router.serializeUrl(adminGuard() as UrlTree)).toBe('/access-denied');
  });

  it('sends only credentials and navigates using the issued JWT role', async () => {
    const harness = await RouterTestingHarness.create();
    const login = await harness.navigateByUrl('/login', LoginComponent);
    const navigate = spyOn(router, 'navigate');
    login.loginForm.setValue({username: 'staff', password: 'test-password'});
    login.onSubmit();
    login.onSubmit();
    const request = http.expectOne(`${API_ORIGIN}/login`);
    expect(request.request.body).toEqual({username: 'staff', password: 'test-password'});
    const token = browserToken('ADMIN');
    expect(token.split('.')[1]).toMatch(/[-_]/);
    request.flush({jwtToken: token, userId: 7, responderId: null});
    expect(auth.getRole()).toBe(Role.ADMIN);
    expect(sessionStorage.getItem('userId')).toBe('7');
    expect(navigate).toHaveBeenCalledOnceWith(['/admin/dashboard']);
    expect(adminGuard()).toBeTrue();
  });

  it('clears a rejected session only if that request used the current token', () => {
    const navigate = spyOn(router, 'navigate');
    const client = TestBed.inject(HttpClient);
    const oldToken = browserToken('ADMIN');
    const currentToken = browserToken('RESPONDER');
    auth.startSession({jwtToken: oldToken, userId: 7, responderId: null}, 'admin');
    client.get(`${API_ORIGIN}/incidents`).subscribe({error: () => {}});
    const oldRequest = http.expectOne(`${API_ORIGIN}/incidents`);
    auth.startSession({jwtToken: currentToken, userId: null, responderId: 12}, 'staff');
    oldRequest.flush(null, {status: 401, statusText: 'Unauthorized'});
    expect(auth.getToken()).toBe(currentToken);
    expect(navigate).not.toHaveBeenCalled();

    client.get(`${API_ORIGIN}/incidents`).subscribe({error: () => {}});
    const request = http.expectOne(`${API_ORIGIN}/incidents`);
    expect(request.request.headers.get('Authorization')).toBe('Bearer ' + currentToken);
    request.flush(null, {status: 401, statusText: 'Unauthorized'});
    expect(auth.getToken()).toBeNull();
    expect(sessionStorage.getItem('responderId')).toBeNull();
    expect(navigate).toHaveBeenCalledOnceWith(['/login'], {queryParams: {session: 'expired'}});
  });

  it('keeps public SOS and role-forbidden errors from signing out an active staff session', () => {
    const navigate = spyOn(router, 'navigate');
    const client = TestBed.inject(HttpClient);
    const token = browserToken('RESPONDER');
    auth.startSession({jwtToken: token, userId: null, responderId: 12}, 'staff');
    client.post(`${API_ORIGIN}/incidents/create`, {}).subscribe({error: () => {}});
    const sos = http.expectOne(`${API_ORIGIN}/incidents/create`);
    expect(sos.request.headers.has('Authorization')).toBeFalse();
    sos.flush(null, {status: 401, statusText: 'Unauthorized'});
    client.get(`${API_ORIGIN}/incidents`).subscribe({error: () => {}});
    http.expectOne(`${API_ORIGIN}/incidents`).flush(null, {status: 403, statusText: 'Forbidden'});
    expect(auth.getToken()).toBe(token);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('accepts a versioned offer and renders the recorded transition', async () => {
    auth.startSession({jwtToken: browserToken('RESPONDER'), userId: null, responderId: 12}, 'staff');
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/responder-dashboard', ResponderDashboardComponent);
    const load = async (state: string, version: number) => {
      http.expectOne(`${API_ORIGIN}/responders/12`).flush({responderId:12, name:'Engine 1', type:'FIREFIGHTER', status:state === 'OFFERED' ? 'AVAILABLE' : 'ASSIGNED', incidentId:42});
      http.expectOne(`${API_ORIGIN}/responders/12/offers`).flush([{id:71,incidentId:42,responderId:12,capability:'FIREFIGHTER',state,version}]);
      http.expectOne(`${API_ORIGIN}/responders/12/activity`).flush([{incident_id:42,state,actor:'staff',reason:'Training'}]);
      await Promise.resolve();
      http.expectOne(`${API_ORIGIN}/incidents/42`).flush({...incident,incidentId:42});
      await Promise.resolve();
      harness.detectChanges();
    };
    await load('OFFERED',1);
    const view = harness.routeNativeElement!;
    expect(view.textContent).toContain('#42');
    const button = [...view.querySelectorAll('button')].find(b => b.textContent?.includes('Accept assignment'))!;
    button.click();
    const reply = http.expectOne(`${API_ORIGIN}/responders/12/offers/71`);
    expect(reply.request.method).toBe('POST');
    expect(reply.request.body).toEqual({action:'ACCEPT',version:1,reason:''});
    reply.flush(null);
    await Promise.resolve();
    await load('ACCEPTED',2);
    expect(view.textContent).toContain('Mark en route');
    expect(view.textContent).toContain('Training');
  });
});
