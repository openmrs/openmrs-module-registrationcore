/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.registrationcore.api.search;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.Assert.assertThat;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.openmrs.Patient;
import org.openmrs.PersonAddress;
import org.openmrs.PersonName;
import org.openmrs.api.db.hibernate.DbSessionFactory;
import org.openmrs.module.registrationcore.api.BaseRegistrationCoreSensitiveTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.util.AopTestUtils;

public class ScoringSimilarPatientSearchAlgorithmTest extends BaseRegistrationCoreSensitiveTest {
	
	@Autowired
	@Qualifier("registrationcore.ScoringSimilarPatientSearchAlgorithm")
	SimilarPatientSearchAlgorithm algorithm;
	
	@Autowired
	@Qualifier("dbSessionFactory")
	DbSessionFactory sessionFactory;
	
	private ScoringSimilarPatientSearchAlgorithm scoring;
	
	@Before
	public void setup() throws Exception {
		executeDataSet("similar_patients_dataset.xml");
		// the bean may be wrapped in a transactional proxy; findCandidates is package-private on the target
		scoring = AopTestUtils.getTargetObject(algorithm);
	}
	
	private Patient typed(String given, String family, String gender, boolean withBirthdate) {
		Patient patient = new Patient();
		patient.addName(new PersonName(given, null, family));
		patient.setGender(gender);
		if (withBirthdate) {
			Calendar calendar = Calendar.getInstance();
			calendar.clear();
			calendar.set(1991, Calendar.NOVEMBER, 11);
			patient.setBirthdate(calendar.getTime());
		}
		return patient;
	}
	
	private Patient typed(String given, String family) {
		return typed(given, family, "F", true);
	}
	
	private List<Integer> ids(List<Patient> patients) {
		List<Integer> ids = new ArrayList<>();
		for (Patient patient : patients) {
			ids.add(patient.getPatientId());
		}
		return ids;
	}
	
	@Test
	public void findCandidates_shouldFindByNamePrefixWithoutGenderBirthdateOrAddressFilter() {
		List<Integer> ids = ids(scoring.findCandidates(typed("Betty", "Okonkwo")));
		assertThat(ids, hasItems(1001, 1002, 1003, 1004, 1005, 1006, 1008, 1009));
	}
	
	@Test
	public void findCandidates_shouldEscapeLikeWildcards() {
		assertTrue(scoring.findCandidates(typed("%%", null)).isEmpty());
	}
	
	@Test
	public void findCandidates_shouldTreatUnderscoreAsLiteral() {
		assertTrue(scoring.findCandidates(typed("B_tty", null)).isEmpty());
	}
	
	@Test
	public void findCandidates_shouldFindNameWithApostrophe() {
		assertThat(ids(scoring.findCandidates(typed("Mery", "O'Brien"))), is(Arrays.asList(1010)));
	}
	
	@Test
	public void findCandidates_shouldFindLiteralWildcardCharacters() {
		assertThat(ids(scoring.findCandidates(typed("Qq", "B_tty%"))), is(Arrays.asList(1011)));
	}
	
	@Test
	public void findCandidates_shouldFindByMiddleNamePrefix() {
		Patient searched = typed("Qq", null);
		searched.getPersonName().setMiddleName("Zel");
		assertThat(ids(scoring.findCandidates(searched)), is(Arrays.asList(1011)));
	}
	
	@Test
	public void findCandidates_shouldTrimBeforeCheckingMinimumLength() {
		assertTrue(scoring.findCandidates(typed(" B ", null)).isEmpty());
	}
	
	@Test
	public void findCandidates_shouldLoadAllNamesOfACandidate() {
		Patient candidate = null;
		for (Patient patient : scoring.findCandidates(typed("Qq", "B_tty%"))) {
			candidate = patient;
		}
		assertThat(candidate.getNames().size(), is(2));
	}
	
	@Test
	public void findCandidates_shouldReturnEmptyWhenGivenAndFamilyShorterThanTwo() {
		assertTrue(scoring.findCandidates(typed("B", null)).isEmpty());
	}
	
	@Test
	public void findCandidates_shouldSearchWhenGivenHasTwoCharacters() {
		assertThat(ids(scoring.findCandidates(typed("Be", null))), hasItem(1001));
	}
	
	@Test
	public void findCandidates_shouldReturnEmptyWithoutGenderOrBirthdate() {
		assertTrue(scoring.findCandidates(typed("Betty", "Okonkwo", null, true)).isEmpty());
		assertTrue(scoring.findCandidates(typed("Betty", "Okonkwo", "F", false)).isEmpty());
	}
	
	@Test
	public void findCandidates_shouldNotReturnVoidedPatients() {
		assertThat(ids(scoring.findCandidates(typed("Betty", "Okonkwo"))), not(hasItem(1007)));
	}
	
	@Test
	public void findCandidates_shouldIgnoreVoidedNames() {
		assertThat(ids(scoring.findCandidates(typed("Betty", "Zzz"))), not(hasItem(1008)));
	}
	
	@Test
	public void findCandidates_shouldReturnEachPatientOnce() {
		assertThat(Collections.frequency(ids(scoring.findCandidates(typed("Betty", "Okonkwo"))), 1009), is(1));
	}
	
	@Test
	public void findCandidates_shouldApplyCandidateLimit() {
		ScoringSimilarPatientSearchAlgorithm limited = new ScoringSimilarPatientSearchAlgorithm(sessionFactory, 2);
		assertThat(ids(limited.findCandidates(typed("Betty", "Okonkwo"))), is(Arrays.asList(1001, 1002)));
	}
	
	private Patient typedWithAddress() {
		Patient patient = typed("Betty", "Okonkwo");
		PersonAddress address = new PersonAddress();
		address.setCityVillage("Kijiji");
		address.setCountry("Kenya");
		patient.addAddress(address);
		return patient;
	}
	
	private List<PatientAndMatchQuality> search(Patient patient, Double cutoff, Integer max) {
		return algorithm.findSimilarPatients(patient, null, cutoff, max);
	}
	
	private List<Integer> resultIds(List<PatientAndMatchQuality> results) {
		List<Integer> ids = new ArrayList<>();
		for (PatientAndMatchQuality result : results) {
			ids.add(result.getPatient().getPatientId());
		}
		return ids;
	}
	
	private PatientAndMatchQuality find(List<PatientAndMatchQuality> results, int id) {
		for (PatientAndMatchQuality result : results) {
			if (result.getPatient().getPatientId() == id) {
				return result;
			}
		}
		return null;
	}
	
	@Test
	public void findSimilarPatients_shouldReturnScoredMatchesInOrder() {
		List<PatientAndMatchQuality> results = search(typedWithAddress(), 2.0, 10);
		assertThat(resultIds(results), is(Arrays.asList(1001, 1009, 1002, 1008, 1003, 1004, 1005)));
		List<Double> scores = new ArrayList<>();
		for (PatientAndMatchQuality result : results) {
			scores.add(result.getScore());
		}
		assertThat(scores, is(Arrays.asList(15.0, 15.0, 14.0, 13.5, 7.5, 6.0, 3.5)));
	}
	
	@Test
	public void findSimilarPatients_shouldFillFieldResultsForAllFourFields() {
		PatientAndMatchQuality result = find(search(typedWithAddress(), 2.0, 10), 1001);
		List<String> fields = new ArrayList<>();
		List<FieldMatchStatus> statuses = new ArrayList<>();
		List<Double> scores = new ArrayList<>();
		for (FieldMatchResult fieldResult : result.getFieldResults()) {
			fields.add(fieldResult.getField());
			statuses.add(fieldResult.getStatus());
			scores.add(fieldResult.getScore());
		}
		assertThat(fields,
		    contains(FieldMatchResult.NAME, FieldMatchResult.GENDER, FieldMatchResult.BIRTHDATE, FieldMatchResult.ADDRESS));
		assertThat(statuses,
		    contains(FieldMatchStatus.MATCH, FieldMatchStatus.MATCH, FieldMatchStatus.MATCH, FieldMatchStatus.MATCH));
		assertThat(scores, contains(2.0, 1.0, 10.0, 2.0));
		assertThat(result.getMatchedFields(), contains("names.givenName", "names.familyName", "gender", "birthdate",
		    "addresses.cityVillage", "addresses.country"));
	}
	
	@Test
	public void findSimilarPatients_shouldReportDifferentFields() {
		List<PatientAndMatchQuality> results = search(typedWithAddress(), 2.0, 10);
		FieldMatchResult gender = find(results, 1004).getFieldResult(FieldMatchResult.GENDER);
		assertThat(gender.getStatus(), is(FieldMatchStatus.DIFFERENT));
		assertThat(gender.getScore(), is(-8.0));
		assertThat(find(results, 1005).getFieldResult(FieldMatchResult.ADDRESS).getStatus(), is(FieldMatchStatus.MISSING));
	}
	
	@Test
	public void findSimilarPatients_shouldKeepScoreEqualToCutoff() {
		assertThat(resultIds(search(typedWithAddress(), 13.5, 10)), is(Arrays.asList(1001, 1009, 1002, 1008)));
	}
	
	@Test
	public void findSimilarPatients_shouldKeepEveryCandidateWithoutCutoffOrMaxResults() {
		assertThat(resultIds(search(typedWithAddress(), null, null)),
		    is(Arrays.asList(1001, 1009, 1002, 1008, 1003, 1004, 1005, 1006)));
	}
	
	@Test
	public void findSimilarPatients_shouldDropBelowCutoff() {
		assertThat(resultIds(search(typedWithAddress(), 2.0, 10)), not(hasItem(1006)));
	}
	
	@Test
	public void findSimilarPatients_shouldCapAtMaxResults() {
		assertThat(resultIds(search(typedWithAddress(), 2.0, 3)), is(Arrays.asList(1001, 1009, 1002)));
	}
	
	@Test
	public void findSimilarPatients_shouldNotMatchBirthdateWhenSearchedIsEstimated() {
		Patient searched = typedWithAddress();
		searched.setBirthdateEstimated(true);
		PatientAndMatchQuality result = find(search(searched, 2.0, 10), 1001);
		assertThat(result.getFieldResult(FieldMatchResult.BIRTHDATE).getStatus(), is(FieldMatchStatus.SIMILAR));
		assertThat(result.getScore(), is(11.0));
	}
	
	@Test
	public void findSimilarPatients_shouldScoreOnlyNonVoidedNames() {
		PatientAndMatchQuality result = find(search(typedWithAddress(), 2.0, 10), 1008);
		FieldMatchResult name = result.getFieldResult(FieldMatchResult.NAME);
		assertThat(name.getStatus(), is(FieldMatchStatus.SIMILAR));
		assertThat(name.getScore(), is(0.5));
		assertThat(result.getScore(), is(13.5));
	}
}
