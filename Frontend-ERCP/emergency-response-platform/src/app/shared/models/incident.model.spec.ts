import { IncidentType, IncidentTypeMapping } from './incident.model';

describe('Incident type mapping', () => {
  it('sends the backend type for a fire report', () => {
    expect(IncidentTypeMapping[IncidentType.FIRE]).toBe('FIRE');
  });
});
