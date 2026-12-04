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

import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThat;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.time.Period;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.openmrs.api.context.Context;
import org.openmrs.api.context.ContextAuthenticationException;
import org.openmrs.module.webservices.rest.SimpleObject;
import org.openmrs.module.webservices.rest.web.response.InvalidSearchException;
import org.openmrs.module.webservices.rest.web.v1_0.controller.RestControllerTestUtils;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.annotation.RequestMethod;

public class PatientMatchControllerTest extends RestControllerTestUtils {
	
	private static final String URI = "registrationcore/patientmatch";
	
	private static final String JARUS_UUID = "dd5536fd-1691-11df-97a5-7038c432aabf";
	
	@Before
	public void setUp() throws Exception {
		executeDataSet("patients_dataset.xml");
	}
	
	private SimpleObject get(String... parameters) throws Exception {
		MockHttpServletRequest request = request(RequestMethod.GET, URI);
		for (int i = 0; i < parameters.length; i += 2) {
			request.addParameter(parameters[i], parameters[i + 1]);
		}
		return deserialize(handle(request));
	}
	
	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> results(SimpleObject response) {
		return (List<Map<String, Object>>) response.get("results");
	}
	
	@SuppressWarnings("unchecked")
	private Map<String, Object> patient(Map<String, Object> result) {
		return (Map<String, Object>) result.get("patient");
	}
	
	@Test
	public void shouldReturnTheMatchingPatientWithItsScoreAndMatchedFields() throws Exception {
		List<Map<String, Object>> results = results(get("givenName", "Jarus", "familyName", "Rapondi", "gender", "M",
		    "birthdate", "1974-11-02", "cityVillage", "Shiseso"));
		
		assertThat(results.size(), is(1));
		Map<String, Object> match = results.get(0);
		assertThat(patient(match).get("uuid"), is((Object) JARUS_UUID));
		assertTrue(match.get("score") instanceof Number);
		List<?> matchedFields = (List<?>) match.get("matchedFields");
		assertTrue(matchedFields.contains("names.givenName"));
		assertTrue(matchedFields.contains("birthdate"));
	}
	
	@SuppressWarnings("unchecked")
	private String status(Map<String, Object> result, String field) {
		for (Map<String, Object> fieldResult : (List<Map<String, Object>>) result.get("fieldResults")) {
			if (field.equals(fieldResult.get("field"))) {
				assertTrue(fieldResult.get("score") instanceof Number);
				return (String) fieldResult.get("status");
			}
		}
		return null;
	}
	
	@Test
	public void shouldReturnTheResultForEachFieldSearchedOn() throws Exception {
		Map<String, Object> match = results(get("givenName", "Jarus", "familyName", "Rapondi", "gender", "M", "birthdate",
		    "1974-11-02", "cityVillage", "Shiseso")).get(0);
		
		assertThat(((List<?>) match.get("fieldResults")).size(), is(4));
		assertThat(status(match, "name"), is("MATCH"));
		assertThat(status(match, "gender"), is("MATCH"));
		// the same day, but Jarus's recorded birthdate is estimated
		assertThat(status(match, "birthdate"), is("SIMILAR"));
		assertThat(status(match, "address"), is("MATCH"));
	}
	
	@Test
	public void shouldReturnSimilarForAPartialNameAndAnEstimatedAge() throws Exception {
		int age = Period.between(LocalDate.of(1974, 11, 2), LocalDate.now()).getYears();
		Map<String, Object> match = results(
		    get("givenName", "Jar", "familyName", "Rap", "birthdateYears", String.valueOf(age))).get(0);
		
		assertThat(((List<?>) match.get("fieldResults")).size(), is(2));
		assertThat(status(match, "name"), is("SIMILAR"));
		assertThat(status(match, "birthdate"), is("SIMILAR"));
	}
	
	@Test
	public void shouldFindAPatientFromTheStartOfTheirNames() throws Exception {
		List<Map<String, Object>> results = results(get("givenName", "Jar", "familyName", "Rap"));
		
		assertThat(results.size(), is(1));
		assertThat(patient(results.get(0)).get("uuid"), is((Object) JARUS_UUID));
	}
	
	@Test
	public void shouldMatchOnAnEstimatedAge() throws Exception {
		int age = Period.between(LocalDate.of(1974, 11, 2), LocalDate.now()).getYears();
		List<Map<String, Object>> results = results(
		    get("givenName", "Jarus", "gender", "M", "birthdateYears", String.valueOf(age)));
		
		assertThat(results.size(), is(1));
		assertThat(patient(results.get(0)).get("uuid"), is((Object) JARUS_UUID));
		assertTrue(((List<?>) results.get(0).get("matchedFields")).contains("birthdate"));
	}
	
	@Test
	public void shouldReturnNoResultsWhenNobodyMatches() throws Exception {
		assertThat(results(get("givenName", "Nobody", "familyName", "Atall", "gender", "F")).size(), is(0));
	}
	
	@Test
	public void shouldReturnAtMostMaxResults() throws Exception {
		assertTrue(results(get("gender", "M", "maxResults", "1")).size() <= 1);
	}
	
	@Test
	public void shouldUseTheRequestedRepresentation() throws Exception {
		List<Map<String, Object>> results = results(get("givenName", "Jarus", "familyName", "Rapondi", "v", "ref"));
		
		assertTrue(patient(results.get(0)).containsKey("display"));
		assertFalse(patient(results.get(0)).containsKey("person"));
	}
	
	@Test
	public void shouldRunTheExactSearchWhenAsked() throws Exception {
		List<Map<String, Object>> results = results(
		    get("mode", "exact", "givenName", "Jarus", "familyName", "Rapondi", "gender", "M", "birthdate", "1974-11-02"));
		
		assertThat(results.size(), is(1));
		Map<String, Object> match = results.get(0);
		assertThat(patient(match).get("uuid"), is((Object) JARUS_UUID));
		assertThat(match.get("score"), is((Object) null));
		assertThat((List<?>) match.get("matchedFields"), is((List<?>) Arrays.asList("personName", "gender", "birthdate")));
		assertThat(((List<?>) match.get("fieldResults")).size(), is(3));
		assertThat(status(match, "name"), is("MATCH"));
		assertThat(status(match, "gender"), is("MATCH"));
		// Jarus's recorded birthdate is estimated
		assertThat(status(match, "birthdate"), is("SIMILAR"));
	}
	
	@Test
	public void shouldOnlyReportTheFieldsTheExactSearchWasGiven() throws Exception {
		Map<String, Object> match = results(get("mode", "exact", "givenName", "Jarus", "familyName", "Rapondi")).get(0);
		
		assertThat((List<?>) match.get("matchedFields"), is((List<?>) Arrays.asList("personName")));
		assertThat(((List<?>) match.get("fieldResults")).size(), is(1));
	}
	
	@Test
	public void shouldNotFindAPartialNameWithTheExactSearch() throws Exception {
		assertThat(results(get("mode", "exact", "givenName", "Jar", "familyName", "Rap")).size(), is(0));
	}
	
	@Test
	public void shouldReturnAtMostMaxResultsFromTheExactSearch() throws Exception {
		assertThat(results(get("mode", "exact", "gender", "M", "maxResults", "2")).size(), is(2));
	}
	
	@Test(expected = InvalidSearchException.class)
	public void shouldRejectAnUnknownMode() throws Exception {
		get("mode", "strict", "givenName", "Jarus");
	}
	
	@Test(expected = InvalidSearchException.class)
	public void shouldRejectAnExactSearchWithOnlyAnAddress() throws Exception {
		get("mode", "exact", "cityVillage", "Shiseso");
	}
	
	@Test(expected = InvalidSearchException.class)
	public void shouldRejectAnUnknownParameter() throws Exception {
		get("givenName", "Jarus", "age", "50");
	}
	
	@Test(expected = InvalidSearchException.class)
	public void shouldRejectARequestWithoutSearchFields() throws Exception {
		get("maxResults", "5");
	}
	
	@Test(expected = InvalidSearchException.class)
	public void shouldRejectABirthdateThatIsNotIso8601() throws Exception {
		get("givenName", "Jarus", "birthdate", "02/11/1974");
	}
	
	@Test(expected = InvalidSearchException.class)
	public void shouldRejectACutoffThatIsNotANumber() throws Exception {
		get("givenName", "Jarus", "cutoff", "high");
	}
	
	@Test(expected = InvalidSearchException.class)
	public void shouldRejectAMaxResultsThatIsNotANumber() throws Exception {
		get("givenName", "Jarus", "maxResults", "ten");
	}
	
	@Test(expected = InvalidSearchException.class)
	public void shouldRejectAnEstimatedAgeThatIsNotAWholeNumber() throws Exception {
		get("givenName", "Jarus", "birthdateYears", "fifty");
	}
	
	@Test(expected = ContextAuthenticationException.class)
	public void shouldRequireThePrivilegeToViewPatients() throws Exception {
		Context.logout();
		get("givenName", "Jarus", "familyName", "Rapondi");
	}
}
