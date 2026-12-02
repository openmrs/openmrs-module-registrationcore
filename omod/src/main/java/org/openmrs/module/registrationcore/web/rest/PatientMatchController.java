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
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.servlet.http.HttpServletRequest;

import org.apache.commons.lang.StringUtils;
import org.openmrs.Patient;
import org.openmrs.Person;
import org.openmrs.PersonAddress;
import org.openmrs.PersonName;
import org.openmrs.api.context.Context;
import org.openmrs.module.registrationcore.api.RegistrationCoreService;
import org.openmrs.module.registrationcore.api.search.FieldMatchResult;
import org.openmrs.module.registrationcore.api.search.PatientAndMatchQuality;
import org.openmrs.module.webservices.rest.SimpleObject;
import org.openmrs.module.webservices.rest.web.ConversionUtil;
import org.openmrs.module.webservices.rest.web.RestConstants;
import org.openmrs.module.webservices.rest.web.api.RestService;
import org.openmrs.module.webservices.rest.web.representation.Representation;
import org.openmrs.module.webservices.rest.web.response.InvalidSearchException;
import org.openmrs.util.PrivilegeConstants;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * Finds existing patients who may be the same person as a patient being registered, and returns
 * each match with its score, matched fields and the comparison result for each field
 * ({@code fieldResults}). By default it runs the configured fast similar patient search
 * ({@code BasicSimilarPatientSearchAlgorithm} by default), which suits a check while the details
 * are typed. With {@code mode=exact} it runs the configured precise search
 * ({@code BasicExactPatientSearchAlgorithm} by default), for a last check before the patient is
 * saved. The exact search doesn't score its matches, so their score is null.
 * <p>
 * Example:
 * {@code GET /ws/rest/v1/registrationcore/patientmatch?givenName=Jar&familyName=Rap&gender=M}
 * <p>
 * Accepted parameters are the patient's names, {@code gender}, {@code birthdate} (ISO 8601), an
 * estimated age as {@code birthdateYears} or {@code birthdateMonths} (passed to the search as other
 * data points), the address fields, {@code mode} ({@code fast} or {@code exact}), {@code cutoff},
 * {@code maxResults} and {@code v}. Any other parameter, a value that can't be read, or a request
 * without any search fields is rejected with a 400.
 */
@Controller
@RequestMapping(value = "/rest/" + RestConstants.VERSION_1 + "/registrationcore/patientmatch")
public class PatientMatchController {
	
	static final int DEFAULT_MAX_RESULTS = 10;
	
	static final int MAX_RESULTS_LIMIT = 50;
	
	private static final List<String> NAME_FIELDS = Arrays.asList("givenName", "middleName", "familyName");
	
	private static final List<String> ADDRESS_FIELDS = Arrays.asList("address1", "address2", "cityVillage", "countyDistrict",
	    "stateProvince", "country", "postalCode");
	
	static final String MODE_FAST = "fast";
	
	static final String MODE_EXACT = "exact";
	
	private static final List<String> ESTIMATED_AGE_FIELDS = Arrays.asList("birthdateYears", "birthdateMonths");
	
	private static final List<String> EXACT_SEARCH_FIELDS = Arrays.asList("givenName", "middleName", "familyName", "gender",
	    "birthdate", "birthdateYears", "birthdateMonths");
	
	private static final Set<String> SEARCH_FIELDS = new HashSet<String>();
	
	private static final Set<String> ACCEPTED_PARAMETERS = new HashSet<String>();
	
	static {
		SEARCH_FIELDS.addAll(NAME_FIELDS);
		SEARCH_FIELDS.addAll(ADDRESS_FIELDS);
		SEARCH_FIELDS.addAll(ESTIMATED_AGE_FIELDS);
		SEARCH_FIELDS.add("gender");
		SEARCH_FIELDS.add("birthdate");
		ACCEPTED_PARAMETERS.addAll(SEARCH_FIELDS);
		ACCEPTED_PARAMETERS.addAll(Arrays.asList("mode", "cutoff", "maxResults", "v"));
	}
	
	@RequestMapping(method = RequestMethod.GET)
	@ResponseBody
	public SimpleObject findMatches(HttpServletRequest request) {
		Context.requirePrivilege(PrivilegeConstants.GET_PATIENTS);
		
		for (String parameter : request.getParameterMap().keySet()) {
			if (!ACCEPTED_PARAMETERS.contains(parameter)) {
				throw new InvalidSearchException("Unknown parameter: " + parameter);
			}
		}
		boolean hasSearchField = false;
		for (String field : SEARCH_FIELDS) {
			if (getString(request, field) != null) {
				hasSearchField = true;
				break;
			}
		}
		if (!hasSearchField) {
			throw new InvalidSearchException("At least one of " + SEARCH_FIELDS + " is required");
		}
		
		String mode = getString(request, "mode");
		if (mode == null) {
			mode = MODE_FAST;
		} else if (!MODE_FAST.equals(mode) && !MODE_EXACT.equals(mode)) {
			throw new InvalidSearchException("mode must be " + MODE_FAST + " or " + MODE_EXACT);
		}
		if (MODE_EXACT.equals(mode) && !hasAny(request, EXACT_SEARCH_FIELDS)) {
			// the exact search doesn't use the address, so without these it would return anyone
			throw new InvalidSearchException("mode=" + MODE_EXACT + " needs at least one of " + EXACT_SEARCH_FIELDS);
		}
		
		Map<String, Object> otherDataPoints = new HashMap<String, Object>();
		for (String field : ESTIMATED_AGE_FIELDS) {
			Integer value = getWholeNumber(request, field, 0);
			if (value != null) {
				otherDataPoints.put(field, value);
			}
		}
		Double cutoff = getCutoff(request);
		Integer requestedMaxResults = getWholeNumber(request, "maxResults", 1);
		int maxResults = requestedMaxResults != null ? Math.min(requestedMaxResults, MAX_RESULTS_LIMIT)
		        : DEFAULT_MAX_RESULTS;
		
		RegistrationCoreService service = Context.getService(RegistrationCoreService.class);
		Patient patient = toPatient(request);
		List<PatientAndMatchQuality> matches = MODE_EXACT.equals(mode)
		        ? service.findPreciseSimilarPatients(patient, otherDataPoints, cutoff, maxResults)
		        : service.findFastSimilarPatients(patient, otherDataPoints, cutoff, maxResults);
		
		Representation representation = getRepresentation(request);
		List<SimpleObject> results = new ArrayList<SimpleObject>();
		for (PatientAndMatchQuality match : matches) {
			if (match == null || match.getPatient() == null) {
				continue;
			}
			List<String> matchedFields = match.getMatchedFields() != null ? match.getMatchedFields()
			        : Collections.<String> emptyList();
			results.add(
			    new SimpleObject().add("patient", ConversionUtil.convertToRepresentation(match.getPatient(), representation))
			            .add("score", match.getScore()).add("matchedFields", matchedFields)
			            .add("fieldResults", toFieldResults(match.getFieldResults())));
			if (results.size() == maxResults) {
				break;
			}
		}
		return new SimpleObject().add("results", results);
	}
	
	private List<SimpleObject> toFieldResults(List<FieldMatchResult> fieldResults) {
		List<SimpleObject> results = new ArrayList<SimpleObject>();
		for (FieldMatchResult result : fieldResults) {
			results.add(new SimpleObject().add("field", result.getField()).add("status", result.getStatus().name())
			        .add("score", result.getScore()));
		}
		return results;
	}
	
	private Patient toPatient(HttpServletRequest request) {
		Person person = new Person();
		if (hasAny(request, NAME_FIELDS)) {
			PersonName name = new PersonName();
			name.setGivenName(getString(request, "givenName"));
			name.setMiddleName(getString(request, "middleName"));
			name.setFamilyName(getString(request, "familyName"));
			person.addName(name);
		}
		person.setGender(getString(request, "gender"));
		
		String birthdate = getString(request, "birthdate");
		if (birthdate != null) {
			try {
				person.setBirthdate((Date) ConversionUtil.convert(birthdate, Date.class));
			}
			catch (RuntimeException e) {
				throw new InvalidSearchException("birthdate must be an ISO 8601 date, for example 1974-11-02", e);
			}
		}
		
		if (hasAny(request, ADDRESS_FIELDS)) {
			PersonAddress address = new PersonAddress();
			address.setAddress1(getString(request, "address1"));
			address.setAddress2(getString(request, "address2"));
			address.setCityVillage(getString(request, "cityVillage"));
			address.setCountyDistrict(getString(request, "countyDistrict"));
			address.setStateProvince(getString(request, "stateProvince"));
			address.setCountry(getString(request, "country"));
			address.setPostalCode(getString(request, "postalCode"));
			person.addAddress(address);
		}
		return new Patient(person);
	}
	
	private Representation getRepresentation(HttpServletRequest request) {
		String v = getString(request, "v");
		return v != null ? Context.getService(RestService.class).getRepresentation(v) : Representation.DEFAULT;
	}
	
	private Double getCutoff(HttpServletRequest request) {
		String value = getString(request, "cutoff");
		if (value == null) {
			return null;
		}
		try {
			return Double.valueOf(value);
		}
		catch (NumberFormatException e) {
			throw new InvalidSearchException("cutoff must be a number");
		}
	}
	
	private Integer getWholeNumber(HttpServletRequest request, String parameter, int minimum) {
		String value = getString(request, parameter);
		if (value == null) {
			return null;
		}
		try {
			int number = Integer.parseInt(value);
			if (number >= minimum) {
				return number;
			}
		}
		catch (NumberFormatException e) {
			// rejected below
		}
		throw new InvalidSearchException(parameter + " must be a whole number of at least " + minimum);
	}
	
	private static boolean hasAny(HttpServletRequest request, List<String> parameters) {
		for (String parameter : parameters) {
			if (getString(request, parameter) != null) {
				return true;
			}
		}
		return false;
	}
	
	private static String getString(HttpServletRequest request, String parameter) {
		return StringUtils.trimToNull(request.getParameter(parameter));
	}
}
