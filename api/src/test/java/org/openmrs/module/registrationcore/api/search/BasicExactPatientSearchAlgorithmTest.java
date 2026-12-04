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

import org.junit.Test;
import org.openmrs.Location;
import org.openmrs.Patient;
import org.openmrs.PatientIdentifier;
import org.openmrs.PatientIdentifierType;
import org.openmrs.PersonName;
import org.openmrs.api.PatientService;
import org.openmrs.api.PersonService;
import org.openmrs.module.registrationcore.api.BaseRegistrationCoreSensitiveTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.core.Is.is;
import static org.junit.Assert.assertThat;
import static org.junit.Assert.assertTrue;

public class BasicExactPatientSearchAlgorithmTest extends BaseRegistrationCoreSensitiveTest {
	
	@Autowired
	private BasicExactPatientSearchAlgorithm algorithm;
	
	@Autowired
	@Qualifier("personService")
	private PersonService personService;
	
	@Autowired
	@Qualifier("patientService")
	private PatientService patientService;
	
	@Test
	public void shouldMatchOnExactMatch() throws Exception {
		// to make sure we're getting the right match, create another patient with the same gender and birthdate
		Patient other = new Patient();
		other.addIdentifier(new PatientIdentifier("12321", new PatientIdentifierType(2), new Location(1)));
		other.addName(new PersonName("Bob", null, "Notthesame"));
		other.setGender("M");
		other.setBirthdate(date("1975-04-08"));
		patientService.savePatient(other);
		
		Patient patient = buildPatient(buildPersonName(), "M", date("1975-04-08"));
		
		List<PatientAndMatchQuality> matches = algorithm.findSimilarPatients(patient, null, 0d, null);
		assertThat(matches.size(), is(1));
		assertThat(matches.get(0).getPatient().getPatientId(), is(2));
	}
	
	@Test
	public void shouldNotMatchPartialName() throws Exception {
		PersonName name = buildPersonName();
		name.setFamilyName("Horn");
		Patient patient = buildPatient(name, "M", date("1975-04-08"));
		
		List<PatientAndMatchQuality> matches = algorithm.findSimilarPatients(patient, null, 0d, null);
		assertThat(matches.size(), is(0));
	}
	
	@Test
	public void shouldMatchWithBlankNameComponents() throws Exception {
		PersonName name = buildPersonName();
		name.setMiddleName("");
		Patient patient = buildPatient(name, "M", date("1975-04-08"));
		
		List<PatientAndMatchQuality> matches = algorithm.findSimilarPatients(patient, null, 0d, null);
		assertThat(matches.size(), is(1));
		assertThat(matches.get(0).getPatient().getPatientId(), is(2));
	}
	
	@Test
	public void shouldMatchWithBlankNameComponentsInDatabase() throws Exception {
		PersonName name = buildPersonName();
		name.setDegree("III");
		Patient patient = buildPatient(name, "M", date("1975-04-08"));
		
		List<PatientAndMatchQuality> matches = algorithm.findSimilarPatients(patient, null, 0d, null);
		assertThat(matches.size(), is(1));
		assertThat(matches.get(0).getPatient().getPatientId(), is(2));
	}
	
	@Test
	public void shouldNotMatchDifferentGender() throws Exception {
		Patient patient = buildPatient(buildPersonName(), "F", date("1975-04-08"));
		
		List<PatientAndMatchQuality> matches = algorithm.findSimilarPatients(patient, null, 0d, null);
		assertThat(matches.size(), is(0));
	}
	
	@Test
	public void shouldMatchCloseBirthdate() throws Exception {
		Patient patient = buildPatient(buildPersonName(), "M", date("1975-04-01"));
		
		List<PatientAndMatchQuality> matches = algorithm.findSimilarPatients(patient, null, 0d, null);
		assertThat(matches.size(), is(1));
		assertThat(matches.get(0).getPatient().getPatientId(), is(2));
	}
	
	@Test
	public void shouldNotMatchFarBirthdate() throws Exception {
		Patient patient = buildPatient(buildPersonName(), "M", date("1970-04-08"));
		
		List<PatientAndMatchQuality> matches = algorithm.findSimilarPatients(patient, null, 0d, null);
		assertThat(matches.size(), is(0));
	}
	
	@Test
	public void shouldNotMatchForFarEstimatedBirthdate() throws Exception {
		Patient patient = buildPatient(buildPersonName(), "M", null);
		
		Map<String, Object> otherDataPoints = new HashMap<String, Object>();
		otherDataPoints.put("birthdateYears", 80);
		
		List<PatientAndMatchQuality> matches = algorithm.findSimilarPatients(patient, otherDataPoints, 0d, null);
		assertThat(matches.size(), is(0));
	}
	
	@Test
	public void shouldMatchForCloseEstimatedBirthYear() throws Exception {
		Patient patient = buildPatient(buildPersonName(), "M", null);
		
		Map<String, Object> otherDataPoints = new HashMap<String, Object>();
		Calendar cal = Calendar.getInstance();
		otherDataPoints.put("birthdateYears", cal.get(Calendar.YEAR) - 1975);
		
		List<PatientAndMatchQuality> matches = algorithm.findSimilarPatients(patient, otherDataPoints, 0d, null);
		assertThat(matches.size(), is(1));
	}
	
	@Test
	public void shouldMatchForCloseEstimatedBirthMonth() throws Exception {
		Patient patient = buildPatient(buildPersonName(), "M", null);
		
		Map<String, Object> otherDataPoints = new HashMap<String, Object>();
		Calendar cal = Calendar.getInstance();
		otherDataPoints.put("birthdateMonths", (cal.get(Calendar.YEAR) - 1975) * 12); // kind of cheat, should really only have months < 12
		
		List<PatientAndMatchQuality> matches = algorithm.findSimilarPatients(patient, otherDataPoints, 0d, null);
		assertThat(matches.size(), is(1));
	}
	
	@Test
	public void shouldReportEachFieldThatMatched() throws Exception {
		Patient patient = buildPatient(buildPersonName(), "M", date("1975-04-08"));
		
		PatientAndMatchQuality match = onlyResult(patient, null);
		
		assertThat(match.getMatchedFields(), is(Arrays.asList("personName", "gender", "birthdate")));
		assertThat(match.getFieldResults().size(), is(3));
		assertThat(status(match, FieldMatchResult.NAME), is(FieldMatchStatus.MATCH));
		assertThat(status(match, FieldMatchResult.GENDER), is(FieldMatchStatus.MATCH));
		assertThat(status(match, FieldMatchResult.BIRTHDATE), is(FieldMatchStatus.MATCH));
	}
	
	@Test
	public void shouldOnlyReportTheFieldsSearchedOn() throws Exception {
		Patient patient = new Patient();
		patient.addName(buildPersonName());
		
		PatientAndMatchQuality match = onlyResult(patient, null);
		
		assertThat(match.getMatchedFields(), is(Arrays.asList("personName")));
		assertThat(match.getFieldResults().size(), is(1));
		assertThat(status(match, FieldMatchResult.NAME), is(FieldMatchStatus.MATCH));
	}
	
	@Test
	public void shouldReportANameWithAPartTheRecordDoesNotHaveAsSimilar() throws Exception {
		PersonName name = buildPersonName();
		name.setDegree("PhD");
		Patient patient = buildPatient(name, "M", date("1975-04-08"));
		
		PatientAndMatchQuality match = onlyResult(patient, null);
		
		assertThat(status(match, FieldMatchResult.NAME), is(FieldMatchStatus.SIMILAR));
		assertTrue(match.getMatchedFields().contains("personName"));
	}
	
	@Test
	public void shouldReportABirthdateWithinAYearAsSimilar() throws Exception {
		Patient patient = buildPatient(buildPersonName(), "M", date("1975-06-30"));
		
		PatientAndMatchQuality match = onlyResult(patient, null);
		
		assertThat(status(match, FieldMatchResult.BIRTHDATE), is(FieldMatchStatus.SIMILAR));
		assertTrue(match.getMatchedFields().contains("birthdate"));
	}
	
	@Test
	public void shouldReportABirthdateFromAnEstimatedAgeAsSimilar() throws Exception {
		Patient patient = buildPatient(buildPersonName(), "M", null);
		Map<String, Object> otherDataPoints = new HashMap<String, Object>();
		otherDataPoints.put("birthdateYears", Calendar.getInstance().get(Calendar.YEAR) - 1975);
		
		PatientAndMatchQuality match = onlyResult(patient, otherDataPoints);
		
		assertThat(status(match, FieldMatchResult.BIRTHDATE), is(FieldMatchStatus.SIMILAR));
	}
	
	@Test
	public void shouldReturnAPatientOnceWhenSeveralOfTheirNamesMatch() throws Exception {
		Patient existing = patientService.getPatient(2);
		existing.addName(new PersonName("Horatio", null, "Hornblower"));
		patientService.savePatient(existing);
		Patient patient = new Patient();
		patient.addName(new PersonName("Horatio", null, "Hornblower"));
		
		List<PatientAndMatchQuality> matches = algorithm.findSimilarPatients(patient, null, 0d, null);
		
		assertThat(matches.size(), is(1));
		assertThat(matches.get(0).getPatient().getPatientId(), is(2));
	}
	
	@Test
	public void shouldReturnAtMostMaxResults() throws Exception {
		Patient patient = new Patient();
		patient.setGender("M");
		assertTrue(algorithm.findSimilarPatients(patient, null, 0d, null).size() > 1);
		
		assertThat(algorithm.findSimilarPatients(patient, null, 0d, 1).size(), is(1));
	}
	
	@Test
	public void shouldKeepTheCutoffAsTheScore() throws Exception {
		Patient patient = buildPatient(buildPersonName(), "M", date("1975-04-08"));
		
		List<PatientAndMatchQuality> matches = algorithm.findSimilarPatients(patient, null, 2d, null);
		
		assertThat(matches.get(0).getScore(), is(2d));
	}
	
	private PatientAndMatchQuality onlyResult(Patient patient, Map<String, Object> otherDataPoints) {
		List<PatientAndMatchQuality> matches = algorithm.findSimilarPatients(patient, otherDataPoints, null, null);
		assertThat(matches.size(), is(1));
		assertThat(matches.get(0).getPatient().getPatientId(), is(2));
		return matches.get(0);
	}
	
	private FieldMatchStatus status(PatientAndMatchQuality match, String field) {
		FieldMatchResult result = match.getFieldResult(field);
		return result != null ? result.getStatus() : null;
	}
	
	private PersonName buildPersonName() {
		PersonName name = new PersonName();
		name.setPrefix("Mr.");
		name.setGivenName("Horatio");
		name.setMiddleName("Test");
		name.setFamilyName("Hornblower");
		name.setFamilyNameSuffix("Esq.");
		return name;
	}
	
	private Date date(String ymd) throws ParseException {
		return new SimpleDateFormat("yyyy-MM-dd").parse(ymd);
	}
	
	private Patient buildPatient(PersonName name, String gender, Date birthdate) {
		Patient patient = new Patient();
		patient.addName(name);
		patient.setGender(gender);
		patient.setBirthdate(birthdate);
		patient.setBirthdateEstimated(false);
		
		return patient;
	}
	
}
