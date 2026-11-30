package org.sfa.request.service.impl;

import lombok.RequiredArgsConstructor;
import org.sfa.request.dto.EnumsResponse;
import org.sfa.request.model.entity.RequestFor;
import org.sfa.request.model.entity.RequestIsLeadVolunteer;
import org.sfa.request.model.entity.RequestPriority;
import org.sfa.request.model.entity.RequestStatus;
import org.sfa.request.model.entity.RequestType;
import org.sfa.request.repository.RequestForRepository;
import org.sfa.request.repository.RequestIsLeadVolunteerRepository;
import org.sfa.request.repository.RequestPriorityRepository;
import org.sfa.request.repository.RequestStatusRepository;
import org.sfa.request.repository.RequestTypeRepository;
import org.sfa.request.service.api.EnumService;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class EnumServiceImpl implements EnumService {

    private final RequestForRepository requestForRepository;
    private final RequestPriorityRepository requestPriorityRepository;
    private final RequestStatusRepository requestStatusRepository;
    private final RequestTypeRepository requestTypeRepository;
    private final RequestIsLeadVolunteerRepository requestIsLeadVolunteerRepository;

    @Override
    public EnumsResponse getAllEnums() {
        return new EnumsResponse(
                toOrderedMap(requestForRepository.findAll(),
                        RequestFor::getRequestForId, RequestFor::getRequestFor),
                toOrderedMap(requestPriorityRepository.findAll(),
                        RequestPriority::getPriorityId, RequestPriority::getPriority),
                toOrderedMap(requestStatusRepository.findAll(),
                        RequestStatus::getRequestStatusId, RequestStatus::getStatus),
                toOrderedMap(requestTypeRepository.findAll(),
                        RequestType::getRequestTypeId, RequestType::getType),
                toOrderedMap(requestIsLeadVolunteerRepository.findAll(),
                        RequestIsLeadVolunteer::getReqIsleadId, RequestIsLeadVolunteer::getReqIslead)
        );
    }

    /**
     * TreeMap so the values always come back in id order; Collectors.toMap would
     * produce a HashMap and leave the order to chance.
     */
    private <T> Map<Integer, String> toOrderedMap(java.util.List<T> rows,
                                                  Function<T, Integer> id,
                                                  Function<T, String> name) {
        Map<Integer, String> result = new TreeMap<>();
        rows.forEach(row -> result.put(id.apply(row), name.apply(row)));
        return result;
    }
}
