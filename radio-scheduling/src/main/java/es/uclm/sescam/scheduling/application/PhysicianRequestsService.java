package es.uclm.sescam.scheduling.application;

import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestFilter;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.SlotDto;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * The requests of the physician of the session with the date and room of their appointment (CU-08, D-55). It lives
 * here and not in {@code radio-request} because this module already depends on that one (D-05): the requests come
 * from {@link IRequestService#find(RequestFilter)}, which only returns the physician's own requests (D-47) and audits
 * them, and the appointment from {@link AppointmentLookupService}, which audits each read (D-10). Nothing changes.
 */
@Service
public class PhysicianRequestsService {

    private final IRequestService requests;
    private final AppointmentLookupService lookups;

    public PhysicianRequestsService(IRequestService requests, AppointmentLookupService lookups) {
        this.requests = requests;
        this.lookups = lookups;
    }

    /**
     * Returns the requests of the physician of the session that match the filters, newest first. Only a
     * {@code SCHEDULED} request carries an appointment: the others have none or, once performed, no longer need it.
     *
     * @param filter patient, status and priority; {@code null} fields do not filter
     * @return the matching requests, or an empty list (A1)
     * @throws es.uclm.sescam.request.api.InvalidRequestException if the priority is not a configured level (E1)
     */
    @PreAuthorize("hasRole('PHYSICIAN')")
    public List<PhysicianRequestView> findMyRequests(RequestFilter filter) {
        return requests.find(filter).stream()
                .map(request -> new PhysicianRequestView(request, appointmentOf(request)))
                .toList();
    }

    private SlotDto appointmentOf(RequestDto request) {
        if (request.status() != RequestStatus.SCHEDULED) {
            return null;
        }
        return lookups.findCurrentByRequestId(request.id()).map(AppointmentDto::slot).orElse(null);
    }
}
