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
import static org.junit.Assert.assertThat;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.openmrs.api.context.ContextAuthenticationException;
import org.openmrs.api.context.Context;
import org.openmrs.module.webservices.rest.SimpleObject;
import org.openmrs.module.webservices.rest.web.response.IllegalRequestException;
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
	
	private SimpleObject post(String json) throws Exception {
		MockHttpServletRequest request = request(RequestMethod.POST, URI);
		request.setContent(json.getBytes("UTF-8"));
		request.setContentType("application/json");
		return deserialize(handle(request));
	}
	
	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> results(SimpleObject response) {
		return (List<Map<String, Object>>) response.get("results");
	}
	
	@SuppressWarnings("unchecked")
	private String patientUuid(Map<String, Object> result) {
		return (String) ((Map<String, Object>) result.get("patient")).get("uuid");
	}
	
	@Test
	public void shouldReturnTheMatchingPatientWithItsMatchDetails() throws Exception {
		SimpleObject response = post("{\"givenName\":\"Jarus\",\"middleName\":\"Agemba\",\"familyName\":\"Rapondi\","
		        + "\"gender\":\"M\",\"birthdate\":\"1974-11-02\",\"address\":{\"cityVillage\":\"Shiseso\"}}");
		
		List<Map<String, Object>> results = results(response);
		assertThat(results.size(), is(1));
		Map<String, Object> match = results.get(0);
		assertThat(patientUuid(match), is(JARUS_UUID));
		assertTrue(match.containsKey("score"));
		assertTrue(match.get("matchedFields") instanceof List);
		assertTrue(match.get("fieldResults") instanceof List);
	}
	
	@Test
	public void shouldFindAPatientFromTheStartOfTheirNamesByDefault() throws Exception {
		SimpleObject response = post("{\"givenName\":\"Jar\",\"familyName\":\"Rap\"}");
		
		List<Map<String, Object>> results = results(response);
		assertThat(results.size(), is(1));
		assertThat(patientUuid(results.get(0)), is(JARUS_UUID));
		assertTrue(((List<?>) results.get(0).get("matchedFields")).contains("names.familyName"));
	}
	
	@Test
	public void shouldUseThePreciseSearchWhenAsked() throws Exception {
		SimpleObject response = post("{\"givenName\":\"Jarus\",\"middleName\":\"Agemba\",\"familyName\":\"Rapondi\","
		        + "\"gender\":\"M\",\"birthdate\":\"1974-11-02\",\"mode\":\"precise\"}");
		
		List<Map<String, Object>> results = results(response);
		assertThat(results.size(), is(1));
		assertThat(patientUuid(results.get(0)), is(JARUS_UUID));
	}
	
	@Test
	public void shouldReturnNoResultsWhenNobodyMatches() throws Exception {
		SimpleObject response = post("{\"givenName\":\"New\",\"middleName\":\"User\",\"familyName\":\"User\","
		        + "\"gender\":\"F\",\"birthdate\":\"2001-01-01\"}");
		
		assertThat(results(response).size(), is(0));
	}
	
	@Test
	public void shouldMatchOnAnEstimatedAge() throws Exception {
		int age = java.time.Period.between(java.time.LocalDate.of(1974, 11, 2), java.time.LocalDate.now()).getYears();
		SimpleObject response = post("{\"givenName\":\"Jarus\",\"middleName\":\"Agemba\",\"familyName\":\"Rapondi\","
		        + "\"gender\":\"M\",\"age\":" + age + "}");
		
		List<Map<String, Object>> results = results(response);
		assertThat(results.size(), is(1));
		assertThat(patientUuid(results.get(0)), is(JARUS_UUID));
	}
	
	@Test
	public void shouldCapTheNumberOfResults() throws Exception {
		SimpleObject response = post("{\"gender\":\"M\",\"mode\":\"fast\",\"maxResults\":1}");
		
		assertTrue(results(response).size() <= 1);
	}
	
	@Test(expected = IllegalRequestException.class)
	public void shouldRejectAnUnknownMode() throws Exception {
		post("{\"givenName\":\"Jarus\",\"mode\":\"fuzzy\"}");
	}
	
	@Test(expected = IllegalRequestException.class)
	public void shouldRejectANonNumericAge() throws Exception {
		post("{\"givenName\":\"Jarus\",\"age\":\"fifty\"}");
	}
	
	@Test(expected = ContextAuthenticationException.class)
	public void shouldRequireThePrivilegeToViewPatients() throws Exception {
		Context.logout();
		post("{\"givenName\":\"Jarus\",\"familyName\":\"Rapondi\"}");
	}
}
