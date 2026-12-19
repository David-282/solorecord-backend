package com.solorecord.solorecord_backend.clinical.service;

import com.solorecord.solorecord_backend.clinical.data.model.Allergy;
import com.solorecord.solorecord_backend.clinical.data.model.Diagnosis;
import com.solorecord.solorecord_backend.clinical.data.model.Prescription;
import com.solorecord.solorecord_backend.clinical.data.model.VisitNote;
import com.solorecord.solorecord_backend.clinical.data.repository.AllergyRepository;
import com.solorecord.solorecord_backend.clinical.data.repository.DiagnosisRepository;
import com.solorecord.solorecord_backend.clinical.data.repository.PrescriptionRepository;
import com.solorecord.solorecord_backend.clinical.data.repository.VisitNoteRepository;
import com.solorecord.solorecord_backend.clinical.dto.request.AllergyRequest;
import com.solorecord.solorecord_backend.clinical.dto.request.DiagnosisRequest;
import com.solorecord.solorecord_backend.clinical.dto.request.PrescriptionRequest;
import com.solorecord.solorecord_backend.clinical.dto.request.VisitNoteRequest;
import com.solorecord.solorecord_backend.clinical.dto.response.AllergyResponse;
import com.solorecord.solorecord_backend.clinical.dto.response.DiagnosisResponse;
import com.solorecord.solorecord_backend.clinical.dto.response.PatientRecordResponse;
import com.solorecord.solorecord_backend.clinical.dto.response.PrescriptionResponse;
import com.solorecord.solorecord_backend.clinical.dto.response.VisitNoteResponse;
import com.solorecord.solorecord_backend.clinical.exception.AccessNotGrantedException;
import com.solorecord.solorecord_backend.clinical.exception.InvalidDiagnosisLinkException;
import com.solorecord.solorecord_backend.facility.service.FacilityService;
import com.solorecord.solorecord_backend.identity.service.UserService;
import com.solorecord.solorecord_backend.events.model.AccessAttemptDeniedEvent;
import com.solorecord.solorecord_backend.events.model.AllergyRecordedEvent;
import com.solorecord.solorecord_backend.events.model.DiagnosisRecordedEvent;
import com.solorecord.solorecord_backend.events.model.PrescriptionRecordedEvent;
import com.solorecord.solorecord_backend.events.model.RecordViewedEvent;
import com.solorecord.solorecord_backend.events.model.VisitNoteRecordedEvent;
import com.solorecord.solorecord_backend.events.publisher.EventPublisher;
import com.solorecord.solorecord_backend.lab.service.LabService;
import com.solorecord.solorecord_backend.patient.service.AccessGrantService;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@AllArgsConstructor
public class ClinicalServiceImpl implements ClinicalService {

    private final DiagnosisRepository diagnosisRepository;
    private final PrescriptionRepository prescriptionRepository;
    private final AllergyRepository allergyRepository;
    private final VisitNoteRepository visitNoteRepository;
    private final AccessGrantService accessGrantService;
    private final LabService labService;
    private final EventPublisher eventPublisher;
    private final UserService userService;
    private final FacilityService facilityService;

    @Override
    @Transactional
    public DiagnosisResponse addDiagnosis(UUID doctorId, UUID facilityId, UUID patientId, DiagnosisRequest request) {
        requireAccess(doctorId, facilityId, patientId, "add a diagnosis");

        if (request.testResultId() != null
                && !labService.isCompletedResultForPatient(request.testResultId(), patientId)) {
            throw new InvalidDiagnosisLinkException("Test result is not a completed result for this patient");
        }

        Diagnosis saved = diagnosisRepository.save(new Diagnosis(
                patientId, doctorId, facilityId,
                request.condition().strip(), request.notes(), request.testResultId()));

        eventPublisher.publish(DiagnosisRecordedEvent.of(saved.getId(), patientId, doctorId, facilityId));
        return toResponse(saved);
    }

    @Override
    @Transactional
    public PrescriptionResponse addPrescription(UUID doctorId, UUID facilityId, UUID patientId, PrescriptionRequest request) {
        requireAccess(doctorId, facilityId, patientId, "add a prescription");

        if (request.diagnosisId() != null
                && !diagnosisRepository.existsByIdAndPatientId(request.diagnosisId(), patientId)) {
            throw new InvalidDiagnosisLinkException("Diagnosis does not belong to this patient");
        }

        Prescription saved = prescriptionRepository.save(new Prescription(
                patientId, doctorId, facilityId,
                request.medication().strip(), request.dosage().strip(), request.duration().strip(),
                request.diagnosisId()));

        eventPublisher.publish(PrescriptionRecordedEvent.of(saved.getId(), patientId, doctorId, facilityId));
        return toResponse(saved);
    }

    @Override
    @Transactional
    public AllergyResponse addAllergy(UUID doctorId, UUID facilityId, UUID patientId, AllergyRequest request) {
        requireAccess(doctorId, facilityId, patientId, "add an allergy");

        Allergy saved = allergyRepository.save(new Allergy(
                patientId, doctorId, facilityId, request.allergen().strip(), request.severity().strip()));

        eventPublisher.publish(AllergyRecordedEvent.of(saved.getId(), patientId, doctorId, facilityId));
        return toResponse(saved);
    }

    @Override
    @Transactional
    public VisitNoteResponse addVisitNote(UUID doctorId, UUID facilityId, UUID patientId, VisitNoteRequest request) {
        requireAccess(doctorId, facilityId, patientId, "add a visit note");

        VisitNote saved = visitNoteRepository.save(new VisitNote(
                patientId, doctorId, facilityId,
                request.bloodPressure(), request.temperature(), request.heartRate(),
                request.respiratoryRate(), request.oxygenSaturation(), request.weight(),
                request.otherVitals(), request.notes()));

        eventPublisher.publish(VisitNoteRecordedEvent.of(saved.getId(), patientId, doctorId, facilityId));
        return toResponse(saved);
    }

    // Not read-only: the view is written to the audit trail in this transaction.
    @Override
    @Transactional
    public PatientRecordResponse getRecordForDoctor(UUID doctorId, UUID facilityId, UUID patientId) {
        requireAccess(doctorId, facilityId, patientId, "view the record");
        eventPublisher.publish(RecordViewedEvent.of(doctorId, patientId, facilityId, "CLINICAL_RECORD"));
        return buildRecord(patientId);
    }

    @Override
    @Transactional(readOnly = true)
    public PatientRecordResponse getOwnRecord(UUID patientId) {
        return buildRecord(patientId);
    }

    /**
     * One answer for "no grant", "revoked" and "patient does not exist", so a doctor cannot
     * probe which patient IDs are real. (A grant can only exist for a real patient.)
     */
    private void requireAccess(UUID doctorId, UUID facilityId, UUID patientId, String attempted) {
        if (!accessGrantService.hasActiveAccess(doctorId, facilityId, patientId)) {
            eventPublisher.publish(AccessAttemptDeniedEvent.of(doctorId, patientId, facilityId, attempted));
            throw new AccessNotGrantedException("You do not have active access to this patient's record");
        }
    }

    private PatientRecordResponse buildRecord(UUID patientId) {
        List<Diagnosis> diagnoses = diagnosisRepository.findByPatientIdOrderByDiagnosedAtDesc(patientId);
        List<Prescription> prescriptions = prescriptionRepository.findByPatientIdOrderByPrescribedAtDesc(patientId);
        List<Allergy> allergies = allergyRepository.findByPatientIdOrderByRecordedAtDesc(patientId);
        List<VisitNote> visitNotes = visitNoteRepository.findByPatientIdOrderByVisitedAtDesc(patientId);

        // one lookup for every doctor and facility named anywhere in the record
        Set<UUID> doctorIds = new HashSet<>();
        Set<UUID> facilityIds = new HashSet<>();
        diagnoses.forEach(d -> { doctorIds.add(d.getDoctorId()); facilityIds.add(d.getFacilityId()); });
        prescriptions.forEach(p -> { doctorIds.add(p.getDoctorId()); facilityIds.add(p.getFacilityId()); });
        allergies.forEach(a -> { doctorIds.add(a.getDoctorId()); facilityIds.add(a.getFacilityId()); });
        visitNotes.forEach(v -> { doctorIds.add(v.getDoctorId()); facilityIds.add(v.getFacilityId()); });
        Names names = names(doctorIds, facilityIds);

        return new PatientRecordResponse(
                patientId,
                diagnoses.stream().map(d -> toResponse(d, names)).toList(),
                prescriptions.stream().map(p -> toResponse(p, names)).toList(),
                allergies.stream().map(a -> toResponse(a, names)).toList(),
                visitNotes.stream().map(v -> toResponse(v, names)).toList());
    }

    private record Names(Map<UUID, String> doctors, Map<UUID, String> facilities) {
        String doctor(UUID id) {
            return doctors.get(id);
        }

        String facility(UUID id) {
            return facilities.get(id);
        }
    }

    private Names names(Collection<UUID> doctorIds, Collection<UUID> facilityIds) {
        return new Names(userService.getFullNames(doctorIds), facilityService.getFacilityNames(facilityIds));
    }

    private Names namesFor(UUID doctorId, UUID facilityId) {
        return names(List.of(doctorId), List.of(facilityId));
    }

    private DiagnosisResponse toResponse(Diagnosis d) {
        return toResponse(d, namesFor(d.getDoctorId(), d.getFacilityId()));
    }

    private DiagnosisResponse toResponse(Diagnosis d, Names n) {
        return new DiagnosisResponse(d.getId(), d.getPatientId(), d.getDoctorId(), d.getFacilityId(),
                d.getCondition(), d.getNotes(), d.getTestResultId(), d.getDiagnosedAt(),
                n.doctor(d.getDoctorId()), n.facility(d.getFacilityId()));
    }

    private PrescriptionResponse toResponse(Prescription p) {
        return toResponse(p, namesFor(p.getDoctorId(), p.getFacilityId()));
    }

    private PrescriptionResponse toResponse(Prescription p, Names n) {
        return new PrescriptionResponse(p.getId(), p.getPatientId(), p.getDoctorId(), p.getFacilityId(),
                p.getMedication(), p.getDosage(), p.getDuration(), p.getDiagnosisId(), p.getPrescribedAt(),
                n.doctor(p.getDoctorId()), n.facility(p.getFacilityId()));
    }

    private AllergyResponse toResponse(Allergy a) {
        return toResponse(a, namesFor(a.getDoctorId(), a.getFacilityId()));
    }

    private AllergyResponse toResponse(Allergy a, Names n) {
        return new AllergyResponse(a.getId(), a.getPatientId(), a.getDoctorId(), a.getFacilityId(),
                a.getAllergen(), a.getSeverity(), a.getRecordedAt(),
                n.doctor(a.getDoctorId()), n.facility(a.getFacilityId()));
    }

    private VisitNoteResponse toResponse(VisitNote v) {
        return toResponse(v, namesFor(v.getDoctorId(), v.getFacilityId()));
    }

    private VisitNoteResponse toResponse(VisitNote v, Names n) {
        return new VisitNoteResponse(v.getId(), v.getPatientId(), v.getDoctorId(), v.getFacilityId(),
                v.getBloodPressure(), v.getTemperature(), v.getHeartRate(), v.getRespiratoryRate(),
                v.getOxygenSaturation(), v.getWeight(), v.getOtherVitals(), v.getNotes(), v.getVisitedAt(),
                n.doctor(v.getDoctorId()), n.facility(v.getFacilityId()));
    }
}
