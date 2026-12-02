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

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.Assert.assertThat;

import java.util.Date;
import java.util.Map;
import java.util.HashMap;
import java.util.Calendar;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.openmrs.Patient;
import org.openmrs.Person;
import org.openmrs.PersonAddress;
import org.openmrs.PersonName;
import org.openmrs.api.PersonService;
import org.openmrs.module.registrationcore.api.BaseRegistrationCoreSensitiveTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

public class BasicSimilarPatientSearchAlgorithmTest extends BaseRegistrationCoreSensitiveTest {
	
	@Autowired
	@Qualifier("registrationcore.BasicSimilarPatientSearchAlgorithm")
	SimilarPatientSearchAlgorithm patientSearch;
	
	@Autowired
	@Qualifier("registrationcore.NamePhoneticsPatientSearchAlgorithm")
	SimilarPatientSearchAlgorithm namePhoneticsPatientSearch;
	
	@Autowired
	@Qualifier("personService")
	PersonService personService;
	
	@Before
	public void setup() throws Exception {
		executeDataSet("identifiers_dataset.xml");
		executeDataSet("patients_dataset.xml");
	}
	
	/**
	 * @see BasicSimilarPatientSearchAlgorithm#findSimilarPatients(Patient,Integer)
	 * @verifies find by birthday within two weeks
	 */
	@Test
	public void findSimilarPatients_shouldFindByBirthdayWithinTwoWeeks() throws Exception {
		Person existingPatient = personService.getPerson(17);
		
		Patient patient = new Patient();
		long twoWeeks = 3600000L * 24 * 7 * 2;
		patient.setBirthdate(new Date(existingPatient.getBirthdate().getTime() - twoWeeks));
		
		List<PatientAndMatchQuality> results = patientSearch.findSimilarPatients(patient, null, null, 10);
		
		assertThat(results.size(), is(1));
		Patient foundPatient = results.iterator().next().getPatient();
		assertThat(foundPatient, is(existingPatient));
	}
	
	@Test
	public void findSimilarPatients_shouldGiveAFiniteScoreForTheSameBirthdate() throws Exception {
		Person existingPatient = personService.getPerson(17);
		Patient patient = new Patient();
		patient.setBirthdate(existingPatient.getBirthdate());
		
		List<PatientAndMatchQuality> results = patientSearch.findSimilarPatients(patient, null, null, 10);
		
		assertThat(results.size(), is(1));
		assertThat(Double.isInfinite(results.get(0).getScore()), is(false));
	}
	
	@Test
	public void findSimilarPatients_shouldFindByAnEstimatedAgeInOtherDataPoints() throws Exception {
		Person existingPatient = personService.getPerson(17);
		Calendar birthdate = Calendar.getInstance();
		birthdate.setTime(existingPatient.getBirthdate());
		int age = Calendar.getInstance().get(Calendar.YEAR) - birthdate.get(Calendar.YEAR);
		
		Map<String, Object> otherDataPoints = new HashMap<String, Object>();
		otherDataPoints.put("birthdateYears", age);
		List<PatientAndMatchQuality> results = patientSearch.findSimilarPatients(new Patient(), otherDataPoints, null, 10);
		
		assertThat(results.size(), is(1));
		assertThat(results.get(0).getPatient(), is(existingPatient));
		assertThat(results.get(0).getMatchedFields().contains("birthdate"), is(true));
		
		otherDataPoints.put("birthdateYears", age + 5);
		assertThat(patientSearch.findSimilarPatients(new Patient(), otherDataPoints, null, 10).size(), is(0));
	}
	
	/**
	 * @see BasicSimilarPatientSearchAlgorithm#findSimilarPatients(Patient,Integer)
	 * @verifies find by exact country and exact city
	 */
	@Test
	public void findSimilarPatients_shouldFindByExactCountryAndExactCity() throws Exception {
		Patient patientInUSA = new Patient();
		PersonAddress addressInUSA = new PersonAddress();
		addressInUSA.setCountry("USA");
		patientInUSA.addAddress(addressInUSA);
		
		List<PatientAndMatchQuality> patientsInUSA = patientSearch.findSimilarPatients(patientInUSA, null, null, 10);
		
		assertThat(patientsInUSA.size(), is(1));
		
		PersonAddress personAddress = personService.getPersonAddressByUuid("7418fe01-e7e0-4f0c-ad1b-4b4d845577f9");
		personAddress.setCountry("USA");
		personService.savePerson(personAddress.getPerson());
		
		Patient patient = new Patient();
		
		PersonAddress address = new PersonAddress();
		address.setCountry("USA");
		address.setCityVillage("Indianapolis");
		
		patient.addAddress(address);
		
		List<PatientAndMatchQuality> results = patientSearch.findSimilarPatients(patient, null, null, 10);
		
		assertThat(results.size(), is(1));
		Patient result = results.iterator().next().getPatient();
		assertThat(result.getPersonAddress().getCountry(), is("USA"));
		assertThat(result.getPersonAddress().getCityVillage(), is("Indianapolis"));
	}
	
	/**
	 * @see BasicSimilarPatientSearchAlgorithm#findSimilarPatients(Patient,Integer)
	 * @verifies find by exact gender
	 */
	@Test
	public void findSimilarPatients_shouldFindByExactGender() throws Exception {
		Patient patient = new Patient();
		
		patient.setGender("M");
		
		List<PatientAndMatchQuality> results = patientSearch.findSimilarPatients(patient, null, null, 10);
		
		assertThat(results.size(), is(10));
		for (PatientAndMatchQuality result : results) {
			assertThat(result.getPatient().getGender(), is("M"));
		}
	}
	
	/**
	 * @see BasicSimilarPatientSearchAlgorithm#findSimilarPatients(Patient,Integer)
	 * @verifies find by partial given and partial family name
	 */
	@Test
	public void findSimilarPatients_shouldFindByPartialGivenAndPartialFamilyName() throws Exception {
		Patient patient = new Patient();
		
		PersonName name = new PersonName();
		patient.addName(name);
		name.setGivenName("Sh");
		
		List<PatientAndMatchQuality> results = patientSearch.findSimilarPatients(patient, null, null, 10);
		
		assertThat(results.size(), is(2));
		for (PatientAndMatchQuality result : results) {
			assertThat(result.getPatient().getPersonName().getGivenName(), startsWith("Sh"));
		}
		
		name.setFamilyName("Lenye");
		
		List<PatientAndMatchQuality> finalResults = patientSearch.findSimilarPatients(patient, null, null, 10);
		
		assertThat(finalResults.size(), is(2));
		Patient bestPatient = finalResults.iterator().next().getPatient();
		assertThat(bestPatient.getPersonName().getGivenName(), is("Sharolyne"));
		assertThat(bestPatient.getPersonName().getFamilyName(), is("Lenye"));
	}
	
	@Test
	public void findSimilarPatients_shouldReturnAPatientWithMoreThanOneMatchingNameOnce() throws Exception {
		Patient patient = new Patient();
		PersonName name = new PersonName();
		name.setGivenName("Kiptogom");
		patient.addName(name);
		
		List<PatientAndMatchQuality> results = patientSearch.findSimilarPatients(patient, null, null, 10);
		
		// patients 17 and 98, who has five names given Kiptogom
		assertThat(results.size(), is(2));
	}
	
	@Test
	public void findSimilarPatients_shouldReturnEmptyListIfNoDataToQueryOn() throws Exception {
		Patient patient = new Patient();
		assertThat(patientSearch.findSimilarPatients(patient, null, null, 10).size(), is(0));
		
	}
	
	/**
	 * @see BasicSimilarPatientSearchAlgorithm#findSimilarPatients(Patient,Integer)
	 * @verifies find by phonetic name match
	 */
	@Test
	public void findSimilarPatients_shouldFindByPhoneticNameMatch() throws Exception {
		executeDataSet("name_phonetics_dataset.xml");
		
		Patient patient = new Patient();
		
		PersonName name = new PersonName();
		patient.addName(name);
		name.setGivenName("Jarusz");
		name.setFamilyName("Rapondee");
		
		List<PatientAndMatchQuality> results = namePhoneticsPatientSearch.findSimilarPatients(patient, null, null, 10);
		
		assertThat(results.size(), is(1));
		assertThat(results.get(0).getPatient().getPersonName().getGivenName(), is("Jarus"));
		assertThat(results.get(0).getPatient().getPersonName().getFamilyName(), is("Rapondi"));
	}
	
	private Patient kiptogom(String givenName, String familyName) {
		Patient patient = new Patient();
		PersonName name = new PersonName();
		name.setGivenName(givenName);
		name.setFamilyName(familyName);
		patient.addName(name);
		return patient;
	}
	
	/**
	 * @return the result for patient 17 (Kiptogom Klinsman Karayi), failing if there isn't one
	 */
	private PatientAndMatchQuality resultFor17(Patient patient, Map<String, Object> otherDataPoints) {
		Person existingPatient = personService.getPerson(17);
		for (PatientAndMatchQuality result : patientSearch.findSimilarPatients(patient, otherDataPoints, null, 50)) {
			if (result.getPatient().equals(existingPatient)) {
				return result;
			}
		}
		throw new AssertionError("patient 17 was not found");
	}
	
	@Test
	public void findSimilarPatients_shouldReportAMatchForEachFieldThatAgrees() throws Exception {
		Person existingPatient = personService.getPerson(17);
		Patient patient = kiptogom("Kiptogom", "Karayi");
		patient.setGender("M");
		patient.setBirthdate(existingPatient.getBirthdate());
		PersonAddress address = new PersonAddress();
		address.setCityVillage("Kabuiei");
		patient.addAddress(address);
		
		PatientAndMatchQuality match = resultFor17(patient, null);
		
		assertThat(match.getFieldResults().size(), is(4));
		assertThat(match.getFieldResult(FieldMatchResult.NAME).getStatus(), is(FieldMatchStatus.MATCH));
		assertThat(match.getFieldResult(FieldMatchResult.NAME).getScore(), is(2.0));
		assertThat(match.getFieldResult(FieldMatchResult.GENDER).getStatus(), is(FieldMatchStatus.MATCH));
		assertThat(match.getFieldResult(FieldMatchResult.GENDER).getScore(), is(0.0));
		assertThat(match.getFieldResult(FieldMatchResult.BIRTHDATE).getStatus(), is(FieldMatchStatus.MATCH));
		assertThat(match.getFieldResult(FieldMatchResult.ADDRESS).getStatus(), is(FieldMatchStatus.MATCH));
		assertThat(match.getFieldResult(FieldMatchResult.ADDRESS).getScore(), is(1.0));
		double fieldScores = 0;
		for (FieldMatchResult result : match.getFieldResults()) {
			fieldScores += result.getScore();
		}
		assertThat(fieldScores, closeTo(match.getScore(), 0.000001));
	}
	
	@Test
	public void findSimilarPatients_shouldReportANameThatOnlyStartsTheSameAsSimilar() throws Exception {
		PatientAndMatchQuality match = resultFor17(kiptogom("Kip", "kar"), null);
		
		assertThat(match.getFieldResult(FieldMatchResult.NAME).getStatus(), is(FieldMatchStatus.SIMILAR));
	}
	
	@Test
	public void findSimilarPatients_shouldReportANameWithOnePartDifferentAsSimilar() throws Exception {
		PatientAndMatchQuality match = resultFor17(kiptogom("Kiptogom", "Otieno"), null);
		
		assertThat(match.getFieldResult(FieldMatchResult.NAME).getStatus(), is(FieldMatchStatus.SIMILAR));
		assertThat(match.getFieldResult(FieldMatchResult.NAME).getScore(), is(1.0));
	}
	
	@Test
	public void findSimilarPatients_shouldReportABirthdateWithinTheRangeAsSimilar() throws Exception {
		Person existingPatient = personService.getPerson(17);
		Patient patient = new Patient();
		patient.setBirthdate(new Date(existingPatient.getBirthdate().getTime() - 3600000L * 24 * 7));
		
		PatientAndMatchQuality match = resultFor17(patient, null);
		
		assertThat(match.getFieldResults().size(), is(1));
		assertThat(match.getFieldResult(FieldMatchResult.BIRTHDATE).getStatus(), is(FieldMatchStatus.SIMILAR));
		assertThat(match.getFieldResult(FieldMatchResult.BIRTHDATE).getScore(), is(match.getScore()));
	}
	
	@Test
	public void findSimilarPatients_shouldReportAnEstimatedAgeAsSimilar() throws Exception {
		Person existingPatient = personService.getPerson(17);
		Calendar birthdate = Calendar.getInstance();
		birthdate.setTime(existingPatient.getBirthdate());
		Map<String, Object> otherDataPoints = new HashMap<String, Object>();
		otherDataPoints.put("birthdateYears", Calendar.getInstance().get(Calendar.YEAR) - birthdate.get(Calendar.YEAR));
		
		PatientAndMatchQuality match = resultFor17(new Patient(), otherDataPoints);
		
		assertThat(match.getFieldResult(FieldMatchResult.BIRTHDATE).getStatus(), is(FieldMatchStatus.SIMILAR));
	}
	
	@Test
	public void findSimilarPatients_shouldOnlyReportTheFieldsSearchedOn() throws Exception {
		PatientAndMatchQuality match = resultFor17(kiptogom("Kiptogom", null), null);
		
		assertThat(match.getFieldResults().size(), is(1));
		assertThat(match.getFieldResult(FieldMatchResult.NAME).getStatus(), is(FieldMatchStatus.MATCH));
		assertThat(match.getFieldResult(FieldMatchResult.GENDER), is((FieldMatchResult) null));
		assertThat(match.getFieldResult(FieldMatchResult.BIRTHDATE), is((FieldMatchResult) null));
		assertThat(match.getFieldResult(FieldMatchResult.ADDRESS), is((FieldMatchResult) null));
	}
}
