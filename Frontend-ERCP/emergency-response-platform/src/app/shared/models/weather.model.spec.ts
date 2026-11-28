import { WeatherModel } from './weather.model';

describe('Weather advisory', () => {
  it('preserves the severity and area of an advisory', () => {
    const advisory: WeatherModel = {type: 'Flood', description: 'Rising water', severity: 'high', location: 'Test district'};
    expect([advisory.severity, advisory.location]).toEqual(['high', 'Test district']);
  });
});
