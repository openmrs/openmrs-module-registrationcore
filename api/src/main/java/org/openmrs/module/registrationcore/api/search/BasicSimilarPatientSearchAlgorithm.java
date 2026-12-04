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

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang.time.DateUtils;
import org.hibernate.Criteria;
import org.hibernate.criterion.Conjunction;
import org.hibernate.criterion.Disjunction;
import org.hibernate.criterion.Junction;
import org.hibernate.criterion.MatchMode;
import org.hibernate.criterion.Restrictions;
import org.openmrs.Patient;
import org.openmrs.PersonAddress;
import org.openmrs.PersonAttribute;
import org.openmrs.PersonName;
import org.openmrs.api.db.hibernate.DbSessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * It's a default implementation of {@link SimilarPatientSearchAlgorithm}.
 * <p>
 * It searches by gender, birthdate within +/- two weeks, family, given and middle name, country and
 * city.
 * <p>
 * Names are matched if they start with the given values.
 */
@Service("registrationcore.BasicSimilarPatientSearchAlgorithm")
public class BasicSimilarPatientSearchAlgorithm implements SimilarPatientSearchAlgorithm {
	
	private final DbSessionFactory sessionFactory;
	
	public final long TWO_WEEKS = 3600000L * 24 * 7 * 2;
	
	public long birthdateRangePeriod = TWO_WEEKS;
	
	/**
	 * The range used instead of {@link #birthdateRangePeriod} when there is no birthdate and an
	 * estimated age is passed as "birthdateYears" or "birthdateMonths" in otherDataPoints, since the
	 * birthdate worked out from it can be up to a year out.
	 */
	public long estimatedBirthdateRangePeriod = 3600000L * 24 * 366;
	
	@Autowired
	public BasicSimilarPatientSearchAlgorithm(@Qualifier("dbSessionFactory") DbSessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}
	
	/**
	 * For adding criterion based on patient names.
	 * 
	 * @param criteria the criteria to add to the various name criterion.
	 * @param patient the patient whose names to use for the criteria.
	 * @return the criteria that has name based criterion added.
	 */
	protected Criteria addNameCriteria(Criteria criteria, Patient patient) {
		if (patient.getNames() != null && !patient.getNames().isEmpty()) {
			criteria.createAlias("names", "names");
			for (PersonName name : patient.getNames()) {
				criteria.add(Restrictions.eq("names.voided", false));
				
				Disjunction or = Restrictions.disjunction();
				addLikeIfNotBlankRestriction(or, "names.givenName", name.getGivenName(), MatchMode.START);
				addLikeIfNotBlankRestriction(or, "names.middleName", name.getMiddleName(), MatchMode.START);
				addLikeIfNotBlankRestriction(or, "names.familyName", name.getFamilyName(), MatchMode.START);
				criteria.add(or);
			}
		}
		
		return criteria;
	}
	
	/**
	 * For further filtering a list of patients based on properties for a given patient.
	 * 
	 * @param patients the patients to filter.
	 * @param patient the patient whose properties to use for filtering.
	 * @return the filtered list of patients.
	 */
	protected List<Patient> filterPatients(List<Patient> patients, Patient patient) {
		return patients;
	}
	
	/**
	 * @should find by exact country and exact city
	 * @should find by exact gender
	 * @should find by partial given and partial family name
	 * @should find by birthday within two weeks
	 * @should find by phonetic name match
	 */
	@Override
	@Transactional(readOnly = true)
	public List<PatientAndMatchQuality> findSimilarPatients(Patient patient, Map<String, Object> otherDataPoints,
	        Double cutoff, Integer maxResults) {
		
		// used to track whether we've added any criteria besides voided=false
		boolean hasCriteria = false;
		
		Criteria criteria = sessionFactory.getCurrentSession().createCriteria(Patient.class);
		
		criteria.add(Restrictions.eq("voided", false));
		
		if (!StringUtils.isBlank(patient.getGender())) {
			hasCriteria = true;
			criteria.add(Restrictions.eq("gender", patient.getGender()));
		}
		
		Date birthdate = patient.getBirthdate();
		long birthdatePeriod = birthdateRangePeriod;
		if (birthdate == null) {
			birthdate = getEstimatedBirthdate(otherDataPoints);
			birthdatePeriod = estimatedBirthdateRangePeriod;
		}
		if (birthdate != null) {
			hasCriteria = true;
			addDateWithinPeriodRestriction(criteria, birthdate, birthdatePeriod);
		}
		
		if (patient.getNames() != null && !patient.getNames().isEmpty()) {
			hasCriteria = true;
			addNameCriteria(criteria, patient);
		}
		
		if (patient.getAttributes() != null && !patient.getAttributes().isEmpty()) {
			hasCriteria = true;
			criteria.createAlias("attributes", "attributes");
			
			for (PersonAttribute attribute : patient.getAttributes()) {
				criteria.add(Restrictions.eq("attributes.voided", false));
				
				Conjunction and = Restrictions.conjunction();
				and.add(Restrictions.eq("attributes.attributeType", attribute.getAttributeType()));
				addLikeIfNotBlankRestriction(and, "attributes.value", attribute.getValue(), MatchMode.START);
				
				criteria.add(and);
			}
		}
		
		if (patient.getAddresses() != null && !patient.getAddresses().isEmpty()) {
			hasCriteria = true;
			criteria.createAlias("addresses", "addresses");
			for (PersonAddress address : patient.getAddresses()) {
				criteria.add(Restrictions.eq("addresses.voided", false));
				
				Conjunction and = Restrictions.conjunction();
				addLikeIfNotBlankRestriction(and, "addresses.country", address.getCountry(), MatchMode.EXACT);
				addLikeIfNotBlankRestriction(and, "addresses.stateProvince", address.getStateProvince(), MatchMode.EXACT);
				addLikeIfNotBlankRestriction(and, "addresses.countyDistrict", address.getCountyDistrict(), MatchMode.EXACT);
				addLikeIfNotBlankRestriction(and, "addresses.cityVillage", address.getCityVillage(), MatchMode.EXACT);
				addLikeIfNotBlankRestriction(and, "addresses.postalCode", address.getPostalCode(), MatchMode.EXACT);
				addLikeIfNotBlankRestriction(and, "addresses.address1", address.getAddress1(), MatchMode.START);
				addLikeIfNotBlankRestriction(and, "addresses.address2", address.getAddress2(), MatchMode.START);
				
				criteria.add(and);
			}
		}
		
		// if we haven't added any criteria, don't search, we never want to return the entire patient list
		if (!hasCriteria) {
			return new ArrayList<PatientAndMatchQuality>();
		}
		
		// the joins on names, attributes and addresses return a row for each one that matches
		criteria.setResultTransformer(Criteria.DISTINCT_ROOT_ENTITY);
		
		@SuppressWarnings("unchecked")
		List<Patient> patients = criteria.list();
		
		patients = filterPatients(patients, patient);
		
		List<PatientAndMatchQuality> matches = new ArrayList<PatientAndMatchQuality>();
		
		for (Patient match : patients) {
			List<String> matchedFields = new ArrayList<String>();
			
			double score = 0;
			double birthdateScore = 0;
			double nameScore = 0;
			double addressScore = 0;
			
			if (birthdate != null && match.getBirthdate() != null) {
				long birthdateDistance = Math.abs(birthdate.getTime() - match.getBirthdate().getTime());
				if (birthdateDistance < birthdatePeriod) {
					matchedFields.add("birthdate");
				}
				// a distance of 0 would make the score infinite, which isn't a number in JSON; treat it as 1 ms
				birthdateScore = 1.0 / Math.log(1.0 + Math.max(birthdateDistance, 1));
				score += birthdateScore;
			}
			
			for (PersonName patientName : patient.getNames()) {
				for (PersonName matchName : match.getNames()) {
					double familyNameScore = countStartWithScoreForField(matchName.getFamilyName(),
					    patientName.getFamilyName());
					if (familyNameScore != 0) {
						score += familyNameScore;
						nameScore += familyNameScore;
						matchedFields.add("names.familyName");
					}
					
					double givenNameScore = countStartWithScoreForField(matchName.getGivenName(),
					    patientName.getGivenName());
					if (givenNameScore != 0) {
						matchedFields.add("names.givenName");
						score += givenNameScore;
						nameScore += givenNameScore;
					}
					
					double middleNameScore = countStartWithScoreForField(matchName.getMiddleName(),
					    patientName.getMiddleName());
					if (middleNameScore != 0) {
						matchedFields.add("names.middleName");
						score += middleNameScore;
						nameScore += middleNameScore;
					}
				}
			}
			
			for (PersonAddress patientAddress : patient.getAddresses()) {
				for (PersonAddress matchAddress : match.getAddresses()) {
					if (!StringUtils.isBlank(matchAddress.getCountry())
					        && matchAddress.getCountry().equals(patientAddress.getCountry())) {
						matchedFields.add("addresses.country");
						score += 1;
						addressScore += 1;
					}
					
					if (!StringUtils.isBlank(matchAddress.getCityVillage())
					        && matchAddress.getCityVillage().equals(patientAddress.getCityVillage())) {
						matchedFields.add("addresses.cityVillage");
						score += 1;
						addressScore += 1;
					}
				}
			}
			
			if (cutoff == null || score >= cutoff) {
				List<FieldMatchResult> fieldResults = getFieldResults(patient, match, birthdate,
				    patient.getBirthdate() == null, birthdatePeriod, nameScore, birthdateScore, addressScore);
				matches.add(new PatientAndMatchQuality(match, score, matchedFields, fieldResults));
			}
		}
		
		Collections.sort(matches);
		
		if (maxResults != null && matches.size() > maxResults) {
			return matches.subList(0, maxResults);
		} else {
			return matches;
		}
	}
	
	/**
	 * Compares the match with the searched patient for each field the search was given, so a field that
	 * wasn't searched on isn't reported. The score of each result is that field's part of the overall
	 * score (0 for gender, which isn't scored).
	 *
	 * @param birthdate the birthdate searched on, or null
	 * @param estimatedBirthdate whether the birthdate was worked out from an estimated age, in which
	 *            case it can be similar but never a match
	 */
	protected List<FieldMatchResult> getFieldResults(Patient patient, Patient match, Date birthdate,
	        boolean estimatedBirthdate, long birthdatePeriod, double nameScore, double birthdateScore, double addressScore) {
		List<FieldMatchResult> fieldResults = new ArrayList<FieldMatchResult>();
		
		FieldMatchStatus nameStatus = null;
		for (PersonName patientName : patient.getNames()) {
			nameStatus = closer(nameStatus, compareName(patientName, match));
		}
		if (nameStatus != null) {
			fieldResults.add(new FieldMatchResult(FieldMatchResult.NAME, nameStatus, nameScore));
		}
		
		if (!StringUtils.isBlank(patient.getGender())) {
			FieldMatchStatus genderStatus;
			if (StringUtils.isBlank(match.getGender())) {
				genderStatus = FieldMatchStatus.MISSING;
			} else if (patient.getGender().equalsIgnoreCase(match.getGender())) {
				genderStatus = FieldMatchStatus.MATCH;
			} else {
				genderStatus = FieldMatchStatus.DIFFERENT;
			}
			fieldResults.add(new FieldMatchResult(FieldMatchResult.GENDER, genderStatus, 0));
		}
		
		if (birthdate != null) {
			FieldMatchStatus birthdateStatus;
			if (match.getBirthdate() == null) {
				birthdateStatus = FieldMatchStatus.MISSING;
			} else if (!estimatedBirthdate && !Boolean.TRUE.equals(match.getBirthdateEstimated())
			        && DateUtils.isSameDay(birthdate, match.getBirthdate())) {
				birthdateStatus = FieldMatchStatus.MATCH;
			} else if (Math.abs(birthdate.getTime() - match.getBirthdate().getTime()) < birthdatePeriod) {
				birthdateStatus = FieldMatchStatus.SIMILAR;
			} else {
				birthdateStatus = FieldMatchStatus.DIFFERENT;
			}
			fieldResults.add(new FieldMatchResult(FieldMatchResult.BIRTHDATE, birthdateStatus, birthdateScore));
		}
		
		FieldMatchStatus addressStatus = null;
		for (PersonAddress patientAddress : patient.getAddresses()) {
			addressStatus = closer(addressStatus, compareAddress(patientAddress, match));
		}
		if (addressStatus != null) {
			fieldResults.add(new FieldMatchResult(FieldMatchResult.ADDRESS, addressStatus, addressScore));
		}
		
		return fieldResults;
	}
	
	/**
	 * @return the closest status over the match's names (see {@link #compareParts}), MISSING if it has
	 *         none of the parts searched on, or null if the searched name is blank
	 */
	private FieldMatchStatus compareName(PersonName patientName, Patient match) {
		String[] searched = { patientName.getGivenName(), patientName.getMiddleName(), patientName.getFamilyName() };
		if (allBlank(searched)) {
			return null;
		}
		FieldMatchStatus status = FieldMatchStatus.MISSING;
		for (PersonName matchName : match.getNames()) {
			if (!matchName.getVoided()) {
				String[] stored = { matchName.getGivenName(), matchName.getMiddleName(), matchName.getFamilyName() };
				status = closer(status, compareParts(searched, stored, NAME_PREFIX_PARTS));
			}
		}
		return status;
	}
	
	/**
	 * Compares the address fields the search uses, the same way the search does: country, state,
	 * district, city and postal code must be equal, and address lines must start with the searched
	 * value.
	 *
	 * @return the closest status over the match's addresses, MISSING if it has none of the fields
	 *         searched on, or null if the searched address is blank
	 */
	private FieldMatchStatus compareAddress(PersonAddress patientAddress, Patient match) {
		String[] searched = addressFields(patientAddress);
		if (allBlank(searched)) {
			return null;
		}
		FieldMatchStatus status = FieldMatchStatus.MISSING;
		for (PersonAddress matchAddress : match.getAddresses()) {
			if (!matchAddress.getVoided()) {
				status = closer(status, compareParts(searched, addressFields(matchAddress), ADDRESS_PREFIX_PARTS));
			}
		}
		return status;
	}
	
	private static final boolean[] NAME_PREFIX_PARTS = { true, true, true };
	
	private static final boolean[] ADDRESS_PREFIX_PARTS = { false, false, false, false, false, true, true };
	
	private static String[] addressFields(PersonAddress address) {
		return new String[] { address.getCountry(), address.getStateProvince(), address.getCountyDistrict(),
		        address.getCityVillage(), address.getPostalCode(), address.getAddress1(), address.getAddress2() };
	}
	
	private static boolean allBlank(String[] values) {
		for (String value : values) {
			if (!StringUtils.isBlank(value)) {
				return false;
			}
		}
		return true;
	}
	
	/**
	 * Compares the parts that were searched on, ignoring case.
	 *
	 * @param prefix for each part, whether a stored value that starts with the searched one agrees with
	 *            it, rather than only an equal one
	 * @return MATCH if every searched part is stored and equal, SIMILAR if at least one agrees,
	 *         DIFFERENT if none do, or MISSING if none of the searched parts is stored
	 */
	private static FieldMatchStatus compareParts(String[] searched, String[] stored, boolean[] prefix) {
		int given = 0;
		int compared = 0;
		int equal = 0;
		int agree = 0;
		for (int i = 0; i < searched.length; i++) {
			if (StringUtils.isBlank(searched[i])) {
				continue;
			}
			given++;
			if (StringUtils.isBlank(stored[i])) {
				continue;
			}
			compared++;
			String value = searched[i].trim().toLowerCase();
			String storedValue = stored[i].trim().toLowerCase();
			if (storedValue.equals(value)) {
				equal++;
				agree++;
			} else if (prefix[i] && storedValue.startsWith(value)) {
				agree++;
			}
		}
		if (compared == 0) {
			return FieldMatchStatus.MISSING;
		}
		if (equal == given) {
			return FieldMatchStatus.MATCH;
		}
		return agree > 0 ? FieldMatchStatus.SIMILAR : FieldMatchStatus.DIFFERENT;
	}
	
	/**
	 * @return the closer of the two statuses (MATCH, then SIMILAR, DIFFERENT and MISSING), where null
	 *         means no status yet
	 */
	private static FieldMatchStatus closer(FieldMatchStatus a, FieldMatchStatus b) {
		if (a == null) {
			return b;
		}
		if (b == null) {
			return a;
		}
		return a.ordinal() <= b.ordinal() ? a : b;
	}
	
	/**
	 * Returns a score higher than 0 if value starts with the matches string.
	 * 
	 * @param value
	 * @param matches
	 * @return 0 if not matched and 1 if matched
	 */
	public double countStartWithScoreForField(String value, String matches) {
		if (!StringUtils.isBlank(value) && !StringUtils.isBlank(matches)) {
			if (value.startsWith(matches)) {
				return 1;
			}
		}
		return 0;
	}
	
	/**
	 * Adds a like restriction with the given match mode.
	 * 
	 * @param junction
	 * @param property
	 * @param value
	 * @param matchMode
	 */
	public void addLikeIfNotBlankRestriction(Junction junction, String property, String value, MatchMode matchMode) {
		if (!StringUtils.isBlank(value)) {
			junction.add(Restrictions.like(property, value, matchMode));
		}
	}
	
	/**
	 * Adds a restriction on date to be within +/- the given period in ms.
	 * 
	 * @param criteria
	 * @param date
	 * @param period
	 */
	/**
	 * @return the birthdate worked out from "birthdateYears" or "birthdateMonths" in otherDataPoints,
	 *         the same way {@link BasicExactPatientSearchAlgorithm} does, or null if neither is given
	 */
	private Date getEstimatedBirthdate(Map<String, Object> otherDataPoints) {
		if (otherDataPoints == null) {
			return null;
		}
		Calendar calendar = Calendar.getInstance();
		if (otherDataPoints.get("birthdateYears") != null) {
			calendar.add(Calendar.YEAR, -(Integer) otherDataPoints.get("birthdateYears"));
			return calendar.getTime();
		}
		if (otherDataPoints.get("birthdateMonths") != null) {
			calendar.add(Calendar.MONTH, -(Integer) otherDataPoints.get("birthdateMonths"));
			return calendar.getTime();
		}
		return null;
	}
	
	public void addDateWithinPeriodRestriction(Criteria criteria, Date date, long period) {
		Date low = new Date(date.getTime() - period);
		Date high = new Date(date.getTime() + period);
		criteria.add(Restrictions.between("birthdate", low, high));
	}
}
