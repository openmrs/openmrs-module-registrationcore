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

import org.junit.Before;
import org.junit.Test;
import org.openmrs.Person;
import org.openmrs.User;
import org.openmrs.api.APIAuthenticationException;
import org.openmrs.api.AdministrationService;
import org.openmrs.api.context.Context;
import org.openmrs.api.context.ContextAuthenticationException;
import org.openmrs.module.registrationcore.RegistrationCoreConstants;
import org.openmrs.module.webservices.rest.SimpleObject;
import org.openmrs.module.webservices.rest.web.response.ConversionException;
import org.openmrs.module.webservices.rest.web.response.IllegalRequestException;
import org.openmrs.module.webservices.rest.web.v1_0.controller.RestControllerTestUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.RequestMethod;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;

public class PatientMatchControllerTest extends RestControllerTestUtils {
	
	private static final String URI = "registrationcore/patientmatch";
	
	@Autowired
	private PatientMatchController controller;
	
	@Before
	public void setUp() throws Exception {
		executeDataSet("similar_patients_dataset.xml");
		Context.getAdministrationService().setGlobalProperty(
		    RegistrationCoreConstants.GP_FAST_SIMILAR_PATIENT_SEARCH_ALGORITHM,
		    "registrationcore.ScoringSimilarPatientSearchAlgorithm");
	}
	
	private MockHttpServletRequest typedSearch() {
		MockHttpServletRequest req = request(RequestMethod.GET, URI);
		req.addParameter("givenname", "Betty");
		req.addParameter("familyname", "Okonkwo");
		req.addParameter("gender", "F");
		req.addParameter("birthdate", "1991-11-11");
		req.addParameter("city", "Kijiji");
		req.addParameter("country", "Kenya");
		return req;
	}
	
	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> results(MockHttpServletRequest req) throws Exception {
		SimpleObject body = deserialize(handle(req));
		return (List<Map<String, Object>>) body.get("results");
	}
	
	@SuppressWarnings("unchecked")
	private List<Integer> personIds(List<Map<String, Object>> results) {
		List<Integer> ids = new ArrayList<>();
		for (Map<String, Object> result : results) {
			String uuid = (String) ((Map<String, Object>) result.get("patient")).get("uuid");
			ids.add(Context.getPersonService().getPersonByUuid(uuid).getPersonId());
		}
		return ids;
	}
	
	@Test
	@SuppressWarnings("unchecked")
	public void shouldReturnMatchesWithScoreAndFieldResults() throws Exception {
		List<Map<String, Object>> results = results(typedSearch());
		
		assertThat(results.size(), is(7));
		Map<String, Object> first = results.get(0);
		Person person = Context.getPersonService().getPerson(1001);
		assertThat(((Map<String, Object>) first.get("patient")).get("uuid"), is((Object) person.getUuid()));
		assertThat(first.get("score"), is((Object) 15.0));
		List<Map<String, Object>> fieldResults = (List<Map<String, Object>>) first.get("fieldResults");
		assertThat(fieldResults.get(0).get("field"), is((Object) "name"));
		assertThat(fieldResults.get(0).get("status"), is((Object) "match"));
		assertThat(fieldResults.get(0).get("score"), is((Object) 2.0));
		assertThat((List<String>) first.get("matchedFields"), hasItem("addresses.cityVillage"));
	}
	
	@Test
	@SuppressWarnings("unchecked")
	public void shouldLowercaseStatusesIndependentlyOfDefaultLocale() throws Exception {
		Locale original = Locale.getDefault();
		try {
			Locale.setDefault(new Locale("tr"));
			List<String> statuses = new ArrayList<>();
			for (Map<String, Object> result : results(typedSearch())) {
				for (Map<String, Object> fieldResult : (List<Map<String, Object>>) result.get("fieldResults")) {
					statuses.add((String) fieldResult.get("status"));
				}
			}
			assertThat(statuses, hasItem("similar"));
		}
		finally {
			Locale.setDefault(original);
		}
	}
	
	@Test
	@SuppressWarnings("unchecked")
	public void shouldUseRepresentationFromV() throws Exception {
		MockHttpServletRequest req = typedSearch();
		req.addParameter("v", "custom:(uuid)");
		
		Map<String, Object> patient = (Map<String, Object>) results(req).get(0).get("patient");
		
		assertThat(patient.containsKey("display"), is(false));
		assertThat(patient, hasKey("uuid"));
	}
	
	@Test
	public void shouldUseCutoffParameter() throws Exception {
		MockHttpServletRequest req = typedSearch();
		req.addParameter("cutoff", "10");
		
		assertThat(personIds(results(req)), contains(1001, 1009, 1002, 1008));
	}
	
	@Test
	public void shouldUseMaxResultsParameter() throws Exception {
		MockHttpServletRequest req = typedSearch();
		req.addParameter("maxResults", "2");
		
		assertThat(personIds(results(req)), contains(1001, 1009));
	}
	
	@Test(expected = IllegalRequestException.class)
	public void shouldRejectNonNumericCutoff() throws Exception {
		MockHttpServletRequest req = typedSearch();
		req.addParameter("cutoff", "abc");
		handle(req);
	}
	
	@Test(expected = IllegalRequestException.class)
	public void shouldRejectNonNumericMaxResults() throws Exception {
		MockHttpServletRequest req = typedSearch();
		req.addParameter("maxResults", "abc");
		handle(req);
	}
	
	@Test(expected = IllegalRequestException.class)
	public void shouldRejectMaxResultsBelowRange() throws Exception {
		MockHttpServletRequest req = typedSearch();
		req.addParameter("maxResults", "0");
		handle(req);
	}
	
	@Test(expected = IllegalRequestException.class)
	public void shouldRejectMaxResultsAboveRange() throws Exception {
		MockHttpServletRequest req = typedSearch();
		req.addParameter("maxResults", "51");
		handle(req);
	}
	
	@Test
	@SuppressWarnings("unchecked")
	public void shouldPassBirthdateEstimated() throws Exception {
		MockHttpServletRequest req = typedSearch();
		req.addParameter("birthdateEstimated", "true");
		
		List<Map<String, Object>> fieldResults = (List<Map<String, Object>>) results(req).get(0).get("fieldResults");
		
		String status = null;
		for (Map<String, Object> fieldResult : fieldResults) {
			if ("birthdate".equals(fieldResult.get("field"))) {
				status = (String) fieldResult.get("status");
			}
		}
		assertThat(status, is("similar"));
	}
	
	@Test(expected = ConversionException.class)
	public void shouldRejectBadBirthdate() throws Exception {
		MockHttpServletRequest req = typedSearch();
		req.setParameter("birthdate", "11/11/1991");
		handle(req);
	}
	
	@Test(expected = APIAuthenticationException.class)
	public void shouldRejectUnauthenticatedUser() throws Exception {
		Context.logout();
		handle(typedSearch());
	}
	
	@Test(expected = APIAuthenticationException.class)
	public void shouldRejectUserWithoutGetPatientsPrivilege() throws Exception {
		loginWithoutPrivileges();
		handle(typedSearch());
	}
	
	@Test
	public void shouldUseAlgorithmFromFastSimilarPatientSearchAlgorithmGlobalProperty() throws Exception {
		useBasicSimilarAlgorithm();
		
		assertBasicSimilarAlgorithmResults(results(typedSearch()));
	}
	
	@Test
	public void shouldUseBasicSimilarAlgorithmWhenGlobalPropertyIsNotSet() throws Exception {
		AdministrationService administrationService = Context.getAdministrationService();
		administrationService.purgeGlobalProperty(administrationService
		        .getGlobalPropertyObject(RegistrationCoreConstants.GP_FAST_SIMILAR_PATIENT_SEARCH_ALGORITHM));
		
		assertBasicSimilarAlgorithmResults(results(typedSearch()));
	}
	
	@Test
	public void shouldRespondServerErrorWhenGlobalPropertyNamesMissingBean() throws Exception {
		Context.getAdministrationService().setGlobalProperty(
		    RegistrationCoreConstants.GP_FAST_SIMILAR_PATIENT_SEARCH_ALGORITHM, "registrationcore.NoSuchAlgorithm");
		
		assertThat(statusFor(typedSearch()), is(500));
	}
	
	@Test
	public void shouldRespondServerErrorWhenGlobalPropertyNamesBeanOfWrongType() throws Exception {
		Context.getAdministrationService().setGlobalProperty(
		    RegistrationCoreConstants.GP_FAST_SIMILAR_PATIENT_SEARCH_ALGORITHM, "registrationcore.BasicPatientNameSearch");
		
		assertThat(statusFor(typedSearch()), is(500));
	}
	
	/**
	 * BasicSimilarPatientSearchAlgorithm lists birthdate first in matchedFields and gives no field
	 * results; the scoring algorithm lists the names first.
	 */
	@SuppressWarnings("unchecked")
	private void assertBasicSimilarAlgorithmResults(List<Map<String, Object>> results) {
		assertThat(results, is(not(empty())));
		assertThat((List<String>) results.get(0).get("matchedFields"),
		    contains("birthdate", "names.familyName", "names.givenName", "addresses.country", "addresses.cityVillage"));
		for (Map<String, Object> result : results) {
			assertThat((List<Object>) result.get("fieldResults"), is(empty()));
		}
	}
	
	@Test(expected = IllegalRequestException.class)
	public void shouldRejectNaNCutoff() throws Exception {
		MockHttpServletRequest req = typedSearch();
		req.addParameter("cutoff", "NaN");
		handle(req);
	}
	
	@Test(expected = IllegalRequestException.class)
	public void shouldRejectInfiniteCutoff() throws Exception {
		MockHttpServletRequest req = typedSearch();
		req.addParameter("cutoff", "Infinity");
		handle(req);
	}
	
	@Test
	public void shouldKeepScoreEqualToCutoff() throws Exception {
		MockHttpServletRequest req = typedSearch();
		req.addParameter("cutoff", "13.5");
		
		assertThat(personIds(results(req)), contains(1001, 1009, 1002, 1008));
	}
	
	@Test
	public void shouldAcceptMaxResultsAtBothEndsOfRange() throws Exception {
		MockHttpServletRequest one = typedSearch();
		one.addParameter("maxResults", "1");
		MockHttpServletRequest fifty = typedSearch();
		fifty.addParameter("maxResults", "50");
		
		assertThat(personIds(results(one)), contains(1001));
		assertThat(results(fifty).size(), is(7));
	}
	
	@Test
	public void shouldReturnEmptyResultsWithoutGender() throws Exception {
		MockHttpServletRequest req = typedSearch();
		req.removeParameter("gender");
		
		assertThat(results(req), is(empty()));
	}
	
	@Test
	public void shouldNotSearchBlankRequestWithAnyAlgorithm() throws Exception {
		useBasicSimilarAlgorithm();
		MockHttpServletRequest req = request(RequestMethod.GET, URI);
		req.addParameter("cutoff", "-1");
		req.addParameter("maxResults", "50");
		
		assertThat(results(req), is(empty()));
	}
	
	@Test
	public void shouldNotSearchWithoutBirthdateWithAnyAlgorithm() throws Exception {
		useBasicSimilarAlgorithm();
		MockHttpServletRequest req = typedSearch();
		req.removeParameter("birthdate");
		req.addParameter("cutoff", "-1");
		
		assertThat(results(req), is(empty()));
	}
	
	@Test
	public void shouldNotSearchWithOnlyOneCharacterNamesWithAnyAlgorithm() throws Exception {
		useBasicSimilarAlgorithm();
		MockHttpServletRequest req = typedSearch();
		req.setParameter("givenname", "B");
		req.setParameter("familyname", "O");
		req.addParameter("cutoff", "-1");
		
		assertThat(results(req), is(empty()));
	}
	
	private void useBasicSimilarAlgorithm() {
		Context.getAdministrationService().setGlobalProperty(
		    RegistrationCoreConstants.GP_FAST_SIMILAR_PATIENT_SEARCH_ALGORITHM,
		    "registrationcore.BasicSimilarPatientSearchAlgorithm");
	}
	
	@Test
	@SuppressWarnings("unchecked")
	public void shouldReadEveryAddressParameter() throws Exception {
		MockHttpServletRequest req = typedSearch();
		req.addParameter("address1", "1 Main Road");
		req.addParameter("address2", "Block B");
		req.addParameter("state", "Rift Valley");
		req.addParameter("postalcode", "20100");
		
		Map<String, Object> first = results(req).get(0);
		
		assertThat((List<String>) first.get("matchedFields"),
		    contains("names.givenName", "names.familyName", "gender", "birthdate", "addresses.address1",
		        "addresses.address2", "addresses.cityVillage", "addresses.stateProvince", "addresses.country",
		        "addresses.postalCode"));
	}
	
	@Test
	public void shouldRespondUnauthorizedWhenNotLoggedIn() throws Exception {
		Context.logout();
		
		assertThat(statusFor(typedSearch()), is(401));
	}
	
	@Test
	public void shouldRespondForbiddenWithoutGetPatientsPrivilege() throws Exception {
		loginWithoutPrivileges();
		
		assertThat(statusFor(typedSearch()), is(403));
	}
	
	@Test
	public void shouldRespondServerErrorForContextAuthenticationException() throws Exception {
		// documents why the controller does not use Context.requirePrivilege
		MockHttpServletResponse response = new MockHttpServletResponse();
		controller.handleException(new ContextAuthenticationException("denied"), typedSearch(), response);
		
		assertThat(response.getStatus(), is(500));
	}
	
	private int statusFor(MockHttpServletRequest req) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		try {
			handle(req);
		}
		catch (Exception e) {
			controller.handleException(e, req, response);
		}
		return response.getStatus();
	}
	
	private void loginWithoutPrivileges() throws Exception {
		User user = new User(new Person());
		user.getPerson().setGender("F");
		user.getPerson().addName(new org.openmrs.PersonName("No", null, "Privileges"));
		user.setUsername("noprivs");
		Context.getUserService().createUser(user, "Test1234pass");
		Context.logout();
		Context.authenticate("noprivs", "Test1234pass");
	}
	
	@Test
	@SuppressWarnings("unchecked")
	public void shouldReadMiddleName() throws Exception {
		MockHttpServletRequest req = request(RequestMethod.GET, URI);
		req.addParameter("givenname", "Ann");
		req.addParameter("middlename", "Zelda");
		req.addParameter("familyname", "B_tty%");
		req.addParameter("gender", "F");
		req.addParameter("birthdate", "1991-11-11");
		
		Map<String, Object> first = results(req).get(0);
		
		assertThat(personIds(results(req)).get(0), is(1011));
		assertThat((List<String>) first.get("matchedFields"), hasItem("names.middleName"));
		assertThat(((List<Map<String, Object>>) first.get("fieldResults")).get(0).get("score"), is((Object) 4.0));
	}
}
