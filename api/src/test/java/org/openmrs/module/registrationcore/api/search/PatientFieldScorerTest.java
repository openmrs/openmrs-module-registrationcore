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
import org.openmrs.Patient;
import org.openmrs.PersonAddress;
import org.openmrs.PersonName;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class PatientFieldScorerTest {
	
	private PatientFieldScorer scorer = new PatientFieldScorer();
	
	private static PersonName name(String given, String middle, String family) {
		PersonName n = new PersonName(given, middle, family);
		n.setPreferred(true);
		return n;
	}
	
	private static Patient patientWithName(String given, String middle, String family) {
		Patient p = new Patient();
		p.addName(name(given, middle, family));
		return p;
	}
	
	private static Patient patientWithBirthdate(String iso, boolean estimated) {
		Patient p = new Patient();
		p.setBirthdate(Date.from(LocalDate.parse(iso).atStartOfDay(ZoneId.systemDefault()).toInstant()));
		p.setBirthdateEstimated(estimated);
		return p;
	}
	
	private static PersonAddress address(String city, String country) {
		PersonAddress a = new PersonAddress();
		a.setCityVillage(city);
		a.setCountry(country);
		return a;
	}
	
	private static Patient patientWithAddress(PersonAddress... addresses) {
		Patient p = new Patient();
		for (PersonAddress a : addresses) {
			p.addAddress(a);
		}
		return p;
	}
	
	@Test
	public void compareName_shouldMatchWhenGivenAndFamilyEqualIgnoringCaseAndAccents() {
		PatientFieldScorer.Comparison c = scorer.compareName(patientWithName("Betty", null, "Okonkwo"),
		    patientWithName("BÉTTY", null, "okonkwo"));
		
		assertEquals(FieldMatchStatus.MATCH, c.getStatus());
		assertEquals(2.0, c.getPoints(), 0d);
		assertEquals(Arrays.asList("names.givenName", "names.familyName"), c.getMatchedFields());
	}
	
	@Test
	public void compareName_shouldNotTreatTwoBlankMiddleNamesAsEqual() {
		PatientFieldScorer.Comparison c = scorer.compareName(patientWithName("Betty", " ", "Okonkwo"),
		    patientWithName("Betty", "", "Okonkwo"));
		
		assertEquals(2.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareName_shouldGiveFourWhenAllThreeEqual() {
		PatientFieldScorer.Comparison c = scorer.compareName(patientWithName("Betty", "Amara", "Okonkwo"),
		    patientWithName("Betty", "Amara", "Okonkwo"));
		
		assertEquals(FieldMatchStatus.MATCH, c.getStatus());
		assertEquals(4.0, c.getPoints(), 0d);
		assertEquals(Arrays.asList("names.givenName", "names.middleName", "names.familyName"), c.getMatchedFields());
	}
	
	@Test
	public void compareName_shouldBeSimilarWithHalfPointWhenOnlyFamilyEqual() {
		PatientFieldScorer.Comparison c = scorer.compareName(patientWithName("Betty", null, "Okonkwo"),
		    patientWithName("Bettina", null, "Okonkwo"));
		
		assertEquals(FieldMatchStatus.SIMILAR, c.getStatus());
		assertEquals(0.5, c.getPoints(), 0d);
	}
	
	@Test
	public void compareName_shouldBeSimilarWithZeroWhenNoPartEqual() {
		PatientFieldScorer.Comparison c = scorer.compareName(patientWithName("Betty", null, "Okonkwo"),
		    patientWithName("Bettina", null, "Okonkwo-Mwangi"));
		
		assertEquals(FieldMatchStatus.SIMILAR, c.getStatus());
		assertEquals(0.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareName_shouldIgnoreVoidedCandidateNames() {
		Patient candidate = new Patient();
		PersonName voided = name("Betty", null, "Okonkwo");
		voided.setVoided(true);
		candidate.addName(voided);
		PersonName live = new PersonName("Pretty", null, "Okonkwo");
		candidate.addName(live);
		
		PatientFieldScorer.Comparison c = scorer.compareName(patientWithName("Betty", null, "Okonkwo"), candidate);
		
		assertEquals(FieldMatchStatus.SIMILAR, c.getStatus());
		assertEquals(0.5, c.getPoints(), 0d);
	}
	
	@Test
	public void compareGender_shouldBeMatchDifferentOrMissing() {
		Patient f = new Patient();
		f.setGender("F");
		Patient f2 = new Patient();
		f2.setGender("f");
		Patient m = new Patient();
		m.setGender("M");
		Patient none = new Patient();
		
		PatientFieldScorer.Comparison match = scorer.compareGender(f, f2);
		assertEquals(FieldMatchStatus.MATCH, match.getStatus());
		assertEquals(1.0, match.getPoints(), 0d);
		assertEquals(Arrays.asList("gender"), match.getMatchedFields());
		
		PatientFieldScorer.Comparison different = scorer.compareGender(f, m);
		assertEquals(FieldMatchStatus.DIFFERENT, different.getStatus());
		assertEquals(-8.0, different.getPoints(), 0d);
		
		PatientFieldScorer.Comparison missing = scorer.compareGender(f, none);
		assertEquals(FieldMatchStatus.MISSING, missing.getStatus());
		assertEquals(0.0, missing.getPoints(), 0d);
	}
	
	@Test
	public void compareGender_shouldBeMissingWhenEitherGenderIsUnknown() {
		Patient f = new Patient();
		f.setGender("F");
		Patient u = new Patient();
		u.setGender("u");
		
		for (PatientFieldScorer.Comparison c : Arrays.asList(scorer.compareGender(u, f), scorer.compareGender(f, u),
		    scorer.compareGender(u, u))) {
			assertEquals(FieldMatchStatus.MISSING, c.getStatus());
			assertEquals(0.0, c.getPoints(), 0d);
			assertEquals(Collections.<String> emptyList(), c.getMatchedFields());
		}
	}
	
	@Test
	public void compareGender_shouldBeDifferentForUnrecognizedValue() {
		Patient f = new Patient();
		f.setGender("F");
		Patient male = new Patient();
		male.setGender("male");
		
		PatientFieldScorer.Comparison c = scorer.compareGender(male, f);
		assertEquals(FieldMatchStatus.DIFFERENT, c.getStatus());
		assertEquals(-8.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareBirthdate_shouldMatchSameDay() {
		PatientFieldScorer.Comparison c = scorer.compareBirthdate(patientWithBirthdate("1991-11-11", false),
		    patientWithBirthdate("1991-11-11", false));
		
		assertEquals(FieldMatchStatus.MATCH, c.getStatus());
		assertEquals(10.0, c.getPoints(), 0d);
		assertEquals(Arrays.asList("birthdate"), c.getMatchedFields());
	}
	
	@Test
	public void compareBirthdate_shouldNotMatchWhenSearchedIsEstimated() {
		PatientFieldScorer.Comparison c = scorer.compareBirthdate(patientWithBirthdate("1991-11-11", true),
		    patientWithBirthdate("1991-11-11", false));
		
		assertEquals(FieldMatchStatus.SIMILAR, c.getStatus());
		assertEquals(6.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareBirthdate_shouldNotMatchWhenCandidateIsEstimated() {
		PatientFieldScorer.Comparison c = scorer.compareBirthdate(patientWithBirthdate("1991-11-11", false),
		    patientWithBirthdate("1991-11-11", true));
		
		assertEquals(FieldMatchStatus.SIMILAR, c.getStatus());
		assertEquals(6.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareBirthdate_shouldBeSimilarWithinFiveCompleteYears() {
		PatientFieldScorer.Comparison c = scorer.compareBirthdate(patientWithBirthdate("1991-11-11", false),
		    patientWithBirthdate("1986-11-12", false));
		
		assertEquals(FieldMatchStatus.SIMILAR, c.getStatus());
		assertEquals(2.0, c.getPoints(), 0d);
		assertEquals(Arrays.asList("birthdate"), c.getMatchedFields());
	}
	
	@Test
	public void compareBirthdate_shouldBeDifferentAfterFiveYears() {
		PatientFieldScorer.Comparison c = scorer.compareBirthdate(patientWithBirthdate("1991-11-11", false),
		    patientWithBirthdate("1960-01-01", false));
		
		assertEquals(FieldMatchStatus.DIFFERENT, c.getStatus());
		assertEquals(-8.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareBirthdate_shouldBeMissingWhenEitherNull() {
		PatientFieldScorer.Comparison c1 = scorer.compareBirthdate(new Patient(), patientWithBirthdate("1991-11-11", false));
		PatientFieldScorer.Comparison c2 = scorer.compareBirthdate(patientWithBirthdate("1991-11-11", false), new Patient());
		
		assertEquals(FieldMatchStatus.MISSING, c1.getStatus());
		assertEquals(0.0, c1.getPoints(), 0d);
		assertEquals(FieldMatchStatus.MISSING, c2.getStatus());
	}
	
	@Test
	public void compareAddress_shouldMatchWhenAllTypedFieldsAgree() {
		PatientFieldScorer.Comparison c = scorer.compareAddress(patientWithAddress(address("Kijiji", "Kenya")),
		    patientWithAddress(address("kijiji", "KENYA")));
		
		assertEquals(FieldMatchStatus.MATCH, c.getStatus());
		assertEquals(2.0, c.getPoints(), 0d);
		assertEquals(Arrays.asList("addresses.cityVillage", "addresses.country"), c.getMatchedFields());
	}
	
	@Test
	public void compareAddress_shouldBeSimilarWhenSomeAgree() {
		PatientFieldScorer.Comparison c = scorer.compareAddress(patientWithAddress(address("Kijiji", "Kenya")),
		    patientWithAddress(address("Nairobi", "Kenya")));
		
		assertEquals(FieldMatchStatus.SIMILAR, c.getStatus());
		assertEquals(1.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareAddress_shouldBeSimilarWhenTypedFieldBlankOnCandidate() {
		PatientFieldScorer.Comparison c = scorer.compareAddress(patientWithAddress(address("Kijiji", "Kenya")),
		    patientWithAddress(address(null, "Kenya")));
		
		assertEquals(FieldMatchStatus.SIMILAR, c.getStatus());
		assertEquals(1.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareAddress_shouldBeDifferentWhenNoneAgree() {
		PatientFieldScorer.Comparison c = scorer.compareAddress(patientWithAddress(address("Kijiji", "Kenya")),
		    patientWithAddress(address("Nairobi", "Uganda")));
		
		assertEquals(FieldMatchStatus.DIFFERENT, c.getStatus());
		assertEquals(0.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareAddress_shouldBeMissingWhenNothingTypedOrNoCandidateAddress() {
		PatientFieldScorer.Comparison nothingTyped = scorer.compareAddress(new Patient(),
		    patientWithAddress(address("Kijiji", "Kenya")));
		PatientFieldScorer.Comparison noCandidate = scorer.compareAddress(patientWithAddress(address("Kijiji", "Kenya")),
		    new Patient());
		
		assertEquals(FieldMatchStatus.MISSING, nothingTyped.getStatus());
		assertEquals(0.0, nothingTyped.getPoints(), 0d);
		assertEquals(FieldMatchStatus.MISSING, noCandidate.getStatus());
		assertEquals(0.0, noCandidate.getPoints(), 0d);
	}
	
	@Test
	public void compareAddress_shouldUseBestNonVoidedAddress() {
		PersonAddress voided = address("Kijiji", "Kenya");
		voided.setVoided(true);
		
		PatientFieldScorer.Comparison c = scorer.compareAddress(patientWithAddress(address("Kijiji", "Kenya")),
		    patientWithAddress(voided, address("Nairobi", "Kenya")));
		
		assertEquals(FieldMatchStatus.SIMILAR, c.getStatus());
		assertEquals(1.0, c.getPoints(), 0d);
	}
	
	@Test(expected = IllegalArgumentException.class)
	public void comparison_shouldRejectNullStatus() {
		new PatientFieldScorer.Comparison(null, 0, Collections.<String> emptyList());
	}
	
	@Test
	public void compareName_shouldBeMissingWhenSearchedHasNoName() {
		PatientFieldScorer.Comparison c = scorer.compareName(new Patient(), patientWithName("Betty", null, "Okonkwo"));
		
		assertEquals(FieldMatchStatus.MISSING, c.getStatus());
		assertEquals(0.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareName_shouldBeMissingWhenCandidateHasOnlyVoidedNames() {
		Patient candidate = new Patient();
		PersonName voided = name("Betty", null, "Okonkwo");
		voided.setVoided(true);
		candidate.addName(voided);
		
		PatientFieldScorer.Comparison c = scorer.compareName(patientWithName("Betty", null, "Okonkwo"), candidate);
		
		assertEquals(FieldMatchStatus.MISSING, c.getStatus());
	}
	
	@Test
	public void compareName_shouldUseBestOfSeveralLiveNames() {
		Patient candidate = new Patient();
		candidate.addName(name("Pretty", null, "Okonkwo"));
		PersonName second = new PersonName("Betty", null, "Okonkwo");
		second.setPreferred(false);
		candidate.addName(second);
		
		PatientFieldScorer.Comparison c = scorer.compareName(patientWithName("Betty", null, "Okonkwo"), candidate);
		
		assertEquals(FieldMatchStatus.MATCH, c.getStatus());
		assertEquals(2.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareGender_shouldBeMissingWhenSearchedGenderIsNull() {
		Patient f = new Patient();
		f.setGender("F");
		
		PatientFieldScorer.Comparison c = scorer.compareGender(new Patient(), f);
		
		assertEquals(FieldMatchStatus.MISSING, c.getStatus());
		assertEquals(0.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareBirthdate_shouldBeSimilarWithOnePointAtExactlyFiveYears() {
		PatientFieldScorer.Comparison c = scorer.compareBirthdate(patientWithBirthdate("1991-11-11", false),
		    patientWithBirthdate("1986-11-11", false));
		
		assertEquals(FieldMatchStatus.SIMILAR, c.getStatus());
		assertEquals(1.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareBirthdate_shouldBeDifferentAtSixYears() {
		PatientFieldScorer.Comparison c = scorer.compareBirthdate(patientWithBirthdate("1991-11-11", false),
		    patientWithBirthdate("1985-11-11", false));
		
		assertEquals(FieldMatchStatus.DIFFERENT, c.getStatus());
		assertEquals(-8.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareAddress_shouldCompareAllSixFields() {
		PatientFieldScorer.Comparison c = scorer.compareAddress(patientWithAddress(fullAddress()),
		    patientWithAddress(fullAddress()));
		
		assertEquals(FieldMatchStatus.MATCH, c.getStatus());
		assertEquals(6.0, c.getPoints(), 0d);
		assertEquals(Arrays.asList("addresses.address1", "addresses.address2", "addresses.cityVillage",
		    "addresses.stateProvince", "addresses.country", "addresses.postalCode"), c.getMatchedFields());
	}
	
	private static PersonAddress fullAddress() {
		PersonAddress a = address("Kijiji", "Kenya");
		a.setAddress1("1 Main Road");
		a.setAddress2("Block B");
		a.setStateProvince("Rift Valley");
		a.setPostalCode("20100");
		return a;
	}
	
	@Test
	public void compareAddress_shouldBeMissingWhenCandidateHasOnlyVoidedAddresses() {
		PersonAddress voided = address("Kijiji", "Kenya");
		voided.setVoided(true);
		
		PatientFieldScorer.Comparison c = scorer.compareAddress(patientWithAddress(address("Kijiji", "Kenya")),
		    patientWithAddress(voided));
		
		assertEquals(FieldMatchStatus.MISSING, c.getStatus());
	}
	
	@Test
	public void compareAddress_shouldBeMissingWhenCandidateHasNoValueInAnyTypedField() {
		PatientFieldScorer.Comparison c = scorer.compareAddress(patientWithAddress(address("Kijiji", "Kenya")),
		    patientWithAddress(address(null, " ")));
		
		assertEquals(FieldMatchStatus.MISSING, c.getStatus());
		assertEquals(0.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareAddress_shouldPreferDifferentOverMissingAtZeroPoints() {
		Patient searched = patientWithAddress(address("Kijiji", "Kenya"));
		
		PatientFieldScorer.Comparison differentFirst = scorer.compareAddress(searched,
		    patientWithAddress(address("Nairobi", "Uganda"), address(null, null)));
		PatientFieldScorer.Comparison missingFirst = scorer.compareAddress(searched,
		    patientWithAddress(address(null, null), address("Nairobi", "Uganda")));
		
		assertEquals(FieldMatchStatus.DIFFERENT, differentFirst.getStatus());
		assertEquals(FieldMatchStatus.DIFFERENT, missingFirst.getStatus());
	}
	
	@Test
	public void normalize_shouldLowercaseIndependentlyOfDefaultLocale() {
		Locale original = Locale.getDefault();
		try {
			Locale.setDefault(new Locale("tr"));
			assertEquals("betti", PatientFieldScorer.normalize("BETTI"));
		}
		finally {
			Locale.setDefault(original);
		}
	}
	
	@Test
	public void normalize_shouldReturnNullForBlank() {
		assertNull(PatientFieldScorer.normalize("  "));
	}
	
	@Test
	public void compareBirthdate_shouldBeSimilarWithSixPointsForOneDayApart() {
		PatientFieldScorer.Comparison c = scorer.compareBirthdate(patientWithBirthdate("1991-11-11", false),
		    patientWithBirthdate("1991-11-12", false));
		
		assertEquals(FieldMatchStatus.SIMILAR, c.getStatus());
		assertEquals(6.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareBirthdate_shouldBeDifferentForMuchYoungerCandidate() {
		PatientFieldScorer.Comparison c = scorer.compareBirthdate(patientWithBirthdate("1991-11-11", false),
		    patientWithBirthdate("2020-01-01", false));
		
		assertEquals(FieldMatchStatus.DIFFERENT, c.getStatus());
		assertEquals(-8.0, c.getPoints(), 0d);
	}
	
	@Test
	public void compareBirthdate_shouldBeSimilarForCandidateBornFiveYearsLater() {
		PatientFieldScorer.Comparison c = scorer.compareBirthdate(patientWithBirthdate("1986-11-11", false),
		    patientWithBirthdate("1991-11-11", false));
		
		assertEquals(FieldMatchStatus.SIMILAR, c.getStatus());
		assertEquals(1.0, c.getPoints(), 0d);
	}
}
