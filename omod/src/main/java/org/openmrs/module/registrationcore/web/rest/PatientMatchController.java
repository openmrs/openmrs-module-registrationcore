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
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;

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
import org.openmrs.module.webservices.rest.web.representation.Representation;
import org.openmrs.module.webservices.rest.web.response.IllegalRequestException;
import org.openmrs.util.PrivilegeConstants;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * Finds existing patients who may be the same person as a patient about to be registered, and
 * returns each candidate together with how well it matched: the overall score, the matched fields
 * and, for algorithms that report them, the per-field results.
 * <p>
 * This is a POST so that the demographics being checked are not written to URLs and access logs. It
 * doesn't change any data. The existing {@code GET /patient?matchSimilar=true} search is unchanged.
 * <p>
 * Example request body: <pre>
 * {
 *   "givenName": "Jarus", "middleName": "Agemba", "familyName": "Rapondi",
 *   "gender": "M", "birthdate": "1974-11-02",
 *   "address": { "cityVillage": "Shiseso" },
 *   "mode": "fast", "maxResults": 10
 * }
 * </pre> Instead of {@code birthdate}, an estimated age can be sent as {@code "age": 50}; the
 * search then uses an estimated birthdate of that many years ago. {@code mode} is {@code fast} (the
 * default) or {@code precise}, which select the configured fast and precise search algorithms. The
 * fast one is {@code BasicSimilarPatientSearchAlgorithm} unless configured otherwise. It matches
 * names by how they start, so it suits checking while the form is being filled in.
 */
@Controller
@RequestMapping(value = "/rest/" + RestConstants.VERSION_1 + "/registrationcore/patientmatch")
public class PatientMatchController {
	
	static final int DEFAULT_MAX_RESULTS = 10;
	
	static final int MAX_RESULTS_LIMIT = 50;
	
	private static final String MODE_FAST = "fast";
	
	private static final String MODE_PRECISE = "precise";
	
	@RequestMapping(method = RequestMethod.POST)
	@ResponseBody
	public SimpleObject findMatches(@RequestBody SimpleObject request) {
		Context.requirePrivilege(PrivilegeConstants.GET_PATIENTS);
		
		String requestedMode = getString(request, "mode");
		String mode = requestedMode != null ? requestedMode : MODE_FAST;
		if (!MODE_PRECISE.equals(mode) && !MODE_FAST.equals(mode)) {
			throw new IllegalRequestException("mode must be either '" + MODE_PRECISE + "' or '" + MODE_FAST + "'");
		}
		int maxResults = getMaxResults(request);
		Patient patient = toPatient(request);
		
		RegistrationCoreService service = Context.getService(RegistrationCoreService.class);
		List<PatientAndMatchQuality> matches = MODE_FAST.equals(mode)
		        ? service.findFastSimilarPatients(patient, null, null, maxResults)
		        : service.findPreciseSimilarPatients(patient, null, null, maxResults);
		
		// Not every algorithm sorts its results or honours maxResults, so do both here
		List<PatientAndMatchQuality> ranked = new ArrayList<PatientAndMatchQuality>();
		for (PatientAndMatchQuality match : matches) {
			if (match != null && match.getPatient() != null) {
				ranked.add(match);
			}
		}
		Collections.sort(ranked, (a, b) -> Double.compare(scoreOf(b), scoreOf(a)));
		if (ranked.size() > maxResults) {
			ranked = ranked.subList(0, maxResults);
		}
		
		List<SimpleObject> results = new ArrayList<SimpleObject>();
		for (PatientAndMatchQuality match : ranked) {
			results.add(toResult(match));
		}
		return new SimpleObject().add("results", results);
	}
	
	private SimpleObject toResult(PatientAndMatchQuality match) {
		List<SimpleObject> fieldResults = new ArrayList<SimpleObject>();
		for (FieldMatchResult fieldResult : match.getFieldResults()) {
			fieldResults.add(new SimpleObject().add("field", fieldResult.getField())
			        .add("status", fieldResult.getStatus().name()).add("score", fieldResult.getScore()));
		}
		List<String> matchedFields = match.getMatchedFields() != null ? match.getMatchedFields()
		        : Collections.<String> emptyList();
		return new SimpleObject()
		        .add("patient", ConversionUtil.convertToRepresentation(match.getPatient(), Representation.DEFAULT))
		        .add("score", match.getScore()).add("matchedFields", matchedFields).add("fieldResults", fieldResults);
	}
	
	private static double scoreOf(PatientAndMatchQuality match) {
		return match.getScore() != null ? match.getScore() : 0d;
	}
	
	private int getMaxResults(SimpleObject request) {
		Object value = request.get("maxResults");
		if (value == null) {
			return DEFAULT_MAX_RESULTS;
		}
		int maxResults;
		try {
			maxResults = Integer.parseInt(value.toString());
		}
		catch (NumberFormatException e) {
			throw new IllegalRequestException("maxResults must be a whole number");
		}
		if (maxResults < 1) {
			throw new IllegalRequestException("maxResults must be at least 1");
		}
		return Math.min(maxResults, MAX_RESULTS_LIMIT);
	}
	
	private Patient toPatient(SimpleObject request) {
		Person person = new Person();
		PersonName name = new PersonName();
		name.setGivenName(getString(request, "givenName"));
		name.setMiddleName(getString(request, "middleName"));
		name.setFamilyName(getString(request, "familyName"));
		person.setNames(Collections.singleton(name));
		person.setGender(getString(request, "gender"));
		
		String birthdate = getString(request, "birthdate");
		Object age = request.get("age");
		if (StringUtils.isNotBlank(birthdate)) {
			person.setBirthdate((Date) ConversionUtil.convert(birthdate, Date.class));
			person.setBirthdateEstimated(Boolean.TRUE.equals(request.get("birthdateEstimated")));
		} else if (age != null) {
			person.setBirthdate(birthdateFromAge(age));
			person.setBirthdateEstimated(true);
		}
		
		Object address = request.get("address");
		if (address instanceof Map) {
			@SuppressWarnings("unchecked")
			Map<String, Object> fields = (Map<String, Object>) address;
			PersonAddress personAddress = new PersonAddress();
			personAddress.setAddress1(asString(fields.get("address1")));
			personAddress.setAddress2(asString(fields.get("address2")));
			personAddress.setCityVillage(asString(fields.get("cityVillage")));
			personAddress.setStateProvince(asString(fields.get("stateProvince")));
			personAddress.setCountry(asString(fields.get("country")));
			personAddress.setPostalCode(asString(fields.get("postalCode")));
			person.setAddresses(Collections.singleton(personAddress));
		}
		return new Patient(person);
	}
	
	private Date birthdateFromAge(Object age) {
		int years;
		try {
			years = Integer.parseInt(age.toString());
		}
		catch (NumberFormatException e) {
			throw new IllegalRequestException("age must be a whole number of years");
		}
		if (years < 0 || years > 150) {
			throw new IllegalRequestException("age must be between 0 and 150");
		}
		Calendar calendar = Calendar.getInstance();
		calendar.add(Calendar.YEAR, -years);
		return calendar.getTime();
	}
	
	private static String getString(SimpleObject request, String key) {
		return asString(request.get(key));
	}
	
	private static String asString(Object value) {
		return value != null ? StringUtils.trimToNull(value.toString()) : null;
	}
}
