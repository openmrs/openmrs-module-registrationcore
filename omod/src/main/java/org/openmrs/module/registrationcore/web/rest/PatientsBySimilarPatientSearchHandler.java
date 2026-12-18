/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.registrationcore.web.rest;

import org.openmrs.Patient;
import org.openmrs.api.context.Context;
import org.openmrs.module.registrationcore.api.RegistrationCoreService;
import org.openmrs.module.registrationcore.api.search.PatientAndMatchQuality;
import org.openmrs.module.webservices.rest.web.RequestContext;
import org.openmrs.module.webservices.rest.web.RestConstants;
import org.openmrs.module.webservices.rest.web.resource.api.PageableResult;
import org.openmrs.module.webservices.rest.web.resource.api.SearchConfig;
import org.openmrs.module.webservices.rest.web.resource.api.SearchHandler;
import org.openmrs.module.webservices.rest.web.resource.api.SearchQuery;
import org.openmrs.module.webservices.rest.web.resource.impl.EmptySearchResult;
import org.openmrs.module.webservices.rest.web.resource.impl.NeedsPaging;
import org.openmrs.module.webservices.rest.web.response.ResponseException;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;

@Component
public class PatientsBySimilarPatientSearchHandler implements SearchHandler {
	
	private static final String MATCH_SIMILAR = "matchSimilar";
	
	private final SearchConfig searchConfig = new SearchConfig("registrationCoreFindSimilar",
	        RestConstants.VERSION_1 + "/patient", Arrays.asList("1.8.* - 9.*"),
	        Arrays.asList(
	            new SearchQuery.Builder("Allows you to find similar patients").withRequiredParameters(MATCH_SIMILAR)
	                    .withOptionalParameters(SimilarPatientSearchParameters.NAMES).build()));
	
	@Override
	public SearchConfig getSearchConfig() {
		return this.searchConfig;
	}
	
	@Override
	public PageableResult search(RequestContext requestContext) throws ResponseException {
		String matchSimilar = requestContext.getParameter(MATCH_SIMILAR);
		
		if (Boolean.valueOf(matchSimilar)) {
			Patient patient = SimilarPatientSearchParameters.toPatient(requestContext::getParameter);
			RegistrationCoreService registrationCoreService = Context.getService(RegistrationCoreService.class);
			List<Patient> patientList = new LinkedList<Patient>();
			
			List<PatientAndMatchQuality> patientAndMatchQualityList = registrationCoreService
			        .findPreciseSimilarPatients(patient, null, 2d, 10);
			for (PatientAndMatchQuality matches : patientAndMatchQualityList) {
				patientList.add(matches.getPatient());
			}
			
			return new NeedsPaging<Patient>(patientList, requestContext);
		}
		
		return new EmptySearchResult();
	}
	
}
