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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.apache.commons.lang.StringUtils;
import org.openmrs.Patient;
import org.openmrs.PersonName;
import org.openmrs.api.APIAuthenticationException;
import org.openmrs.api.context.Context;
import org.openmrs.module.registrationcore.RegistrationCoreConstants;
import org.openmrs.module.registrationcore.api.RegistrationCoreService;
import org.openmrs.module.registrationcore.api.search.FieldMatchResult;
import org.openmrs.module.registrationcore.api.search.PatientAndMatchQuality;
import org.openmrs.module.registrationcore.api.search.ScoringSimilarPatientSearchAlgorithm;
import org.openmrs.module.registrationcore.api.search.SimilarPatientSearchAlgorithm;
import org.openmrs.module.webservices.rest.SimpleObject;
import org.openmrs.module.webservices.rest.web.ConversionUtil;
import org.openmrs.module.webservices.rest.web.RestConstants;
import org.openmrs.module.webservices.rest.web.RestUtil;
import org.openmrs.module.webservices.rest.web.representation.Representation;
import org.openmrs.module.webservices.rest.web.response.IllegalRequestException;
import org.openmrs.module.webservices.rest.web.response.ResponseException;
import org.openmrs.module.webservices.rest.web.v1_0.controller.BaseRestController;
import org.openmrs.util.PrivilegeConstants;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * GET /ws/rest/v1/registrationcore/patientmatch finds patients similar to the typed registration
 * details and reports, per match, the score and the result of each compared field. The search runs
 * the algorithm that the registrationcore.fastSimilarPatientSearchAlgorithm global property names,
 * on local patients only: unlike {@link RegistrationCoreService#findFastSimilarPatients}, it never
 * adds MPI matches. Only {@link ScoringSimilarPatientSearchAlgorithm} gives field results; other
 * algorithms give an empty "fieldResults" list.
 * <p>
 * Request parameters: givenname, middlename, familyname, gender, birthdate (a format that
 * webservices.rest accepts, such as yyyy-MM-dd), birthdateEstimated (true or false, default false),
 * address1, address2, city, state, country, postalcode, cutoff (a number, default 2) and maxResults
 * (1 to 50, default 10). The endpoint returns an empty list, without a search, unless gender and
 * birthdate are given and the given name or the family name has at least 2 characters. The caller
 * needs the Get Patients privilege, and for a search also the Get Global Properties privilege,
 * because the endpoint reads the global property with the privileges of the caller.
 * <p>
 * Response: {"results": [...]}, in the order that the algorithm gives. Each result has "patient"
 * (in the representation that v asks for), "score", "matchedFields" and "fieldResults". With
 * {@link ScoringSimilarPatientSearchAlgorithm}, the results are highest score first, then lowest
 * patient id, and "score" is the sum of the field scores, from -16 to 21. "matchedFields" holds
 * Person property paths, for example names.givenName, gender, birthdate and addresses.cityVillage.
 * Each field result has "field" (name, gender, birthdate or address), "score" and "status" (match,
 * similar, different or missing).
 * <p>
 * Errors: 400 for a bad cutoff, maxResults or birthdate, 401 when the caller is not logged in, 403
 * without a required privilege, and 500 when the global property names a bean that does not exist
 * or does not implement SimilarPatientSearchAlgorithm.
 */
@Controller
@RequestMapping("/rest/" + RestConstants.VERSION_1 + "/registrationcore/patientmatch")
public class PatientMatchController extends BaseRestController {
	
	private static final double DEFAULT_CUTOFF = 2d;
	
	private static final int DEFAULT_MAX_RESULTS = 10;
	
	private static final int MAX_RESULTS_LIMIT = 50;
	
	private static final int MIN_NAME_LENGTH = 2;
	
	@RequestMapping(method = RequestMethod.GET)
	@ResponseBody
	public SimpleObject search(HttpServletRequest request, HttpServletResponse response) throws ResponseException {
		// not Context.requirePrivilege: its ContextAuthenticationException gives 500, not 401 or 403
		if (!Context.hasPrivilege(PrivilegeConstants.GET_PATIENTS)) {
			throw new APIAuthenticationException("Privilege required: " + PrivilegeConstants.GET_PATIENTS);
		}
		
		double cutoff = parseCutoff(request.getParameter("cutoff"));
		int maxResults = parseMaxResults(request.getParameter("maxResults"));
		Patient patient = SimilarPatientSearchParameters.toPatient(request::getParameter);
		patient.setBirthdateEstimated(Boolean.parseBoolean(request.getParameter("birthdateEstimated")));
		
		List<SimpleObject> results = new ArrayList<>();
		if (!hasEnoughToSearch(patient)) {
			return new SimpleObject().add("results", results);
		}
		
		List<PatientAndMatchQuality> matches = getAlgorithm().findSimilarPatients(patient, null, cutoff, maxResults);
		
		Representation rep = RestUtil.getRequestContext(request, response, Representation.DEFAULT).getRepresentation();
		for (PatientAndMatchQuality match : matches) {
			results.add(toSimpleObject(match, rep));
		}
		return new SimpleObject().add("results", results);
	}
	
	/**
	 * The bean that the registrationcore.fastSimilarPatientSearchAlgorithm global property names, with
	 * the same default as {@link RegistrationCoreService#findFastSimilarPatients}.
	 */
	private SimilarPatientSearchAlgorithm getAlgorithm() {
		String beanName = Context.getAdministrationService().getGlobalProperty(
		    RegistrationCoreConstants.GP_FAST_SIMILAR_PATIENT_SEARCH_ALGORITHM,
		    "registrationcore.BasicSimilarPatientSearchAlgorithm");
		return Context.getRegisteredComponent(beanName, SimilarPatientSearchAlgorithm.class);
	}
	
	/**
	 * Gender and birthdate are given, and the given name or the family name has at least
	 * {@value #MIN_NAME_LENGTH} characters. Without this check, an algorithm such as
	 * BasicSimilarPatientSearchAlgorithm loads every patient for a blank request.
	 */
	private boolean hasEnoughToSearch(Patient patient) {
		PersonName name = patient.getPersonName();
		return StringUtils.isNotBlank(patient.getGender()) && patient.getBirthdate() != null && name != null
		        && (StringUtils.trimToEmpty(name.getGivenName()).length() >= MIN_NAME_LENGTH
		                || StringUtils.trimToEmpty(name.getFamilyName()).length() >= MIN_NAME_LENGTH);
	}
	
	private SimpleObject toSimpleObject(PatientAndMatchQuality match, Representation rep) {
		List<SimpleObject> fieldResults = new ArrayList<>();
		for (FieldMatchResult fieldResult : match.getFieldResults()) {
			fieldResults.add(new SimpleObject().add("field", fieldResult.getField())
			        .add("status", fieldResult.getStatus().name().toLowerCase(Locale.ROOT))
			        .add("score", fieldResult.getScore()));
		}
		return new SimpleObject().add("patient", ConversionUtil.convertToRepresentation(match.getPatient(), rep))
		        .add("score", match.getScore()).add("matchedFields", match.getMatchedFields())
		        .add("fieldResults", fieldResults);
	}
	
	private double parseCutoff(String value) {
		if (StringUtils.isBlank(value)) {
			return DEFAULT_CUTOFF;
		}
		double cutoff;
		try {
			cutoff = Double.parseDouble(value.trim());
		}
		catch (NumberFormatException e) {
			throw new IllegalRequestException("cutoff must be a number, got '" + value + "'", e);
		}
		if (Double.isNaN(cutoff) || Double.isInfinite(cutoff)) {
			throw new IllegalRequestException("cutoff must be a finite number, got '" + value + "'");
		}
		return cutoff;
	}
	
	private int parseMaxResults(String value) {
		if (StringUtils.isBlank(value)) {
			return DEFAULT_MAX_RESULTS;
		}
		String message = "maxResults must be an integer from 1 to " + MAX_RESULTS_LIMIT + ", got '" + value + "'";
		int maxResults;
		try {
			maxResults = Integer.parseInt(value.trim());
		}
		catch (NumberFormatException e) {
			throw new IllegalRequestException(message, e);
		}
		if (maxResults < 1 || maxResults > MAX_RESULTS_LIMIT) {
			throw new IllegalRequestException(message);
		}
		return maxResults;
	}
}
