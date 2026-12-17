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
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang.StringUtils;
import org.hibernate.Criteria;
import org.hibernate.criterion.Disjunction;
import org.hibernate.criterion.MatchMode;
import org.hibernate.criterion.Order;
import org.hibernate.criterion.Restrictions;
import org.openmrs.Patient;
import org.openmrs.PersonName;
import org.openmrs.api.db.hibernate.DbSessionFactory;
import org.openmrs.api.db.hibernate.HibernateUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A {@link SimilarPatientSearchAlgorithm} that selects candidates by name prefix and then scores
 * them per field.
 */
@Service("registrationcore.ScoringSimilarPatientSearchAlgorithm")
public class ScoringSimilarPatientSearchAlgorithm implements SimilarPatientSearchAlgorithm {
	
	private static final int MIN_NAME_LENGTH = 2;
	
	private final DbSessionFactory sessionFactory;
	
	private final PatientFieldScorer scorer = new PatientFieldScorer();
	
	/**
	 * The most rows the candidate query loads before scoring. It counts joined name rows, so a patient
	 * with two matching names uses two rows.
	 */
	static final int DEFAULT_CANDIDATE_LIMIT = 500;
	
	private final int candidateLimit;
	
	@Autowired
	public ScoringSimilarPatientSearchAlgorithm(@Qualifier("dbSessionFactory") DbSessionFactory sessionFactory) {
		this(sessionFactory, DEFAULT_CANDIDATE_LIMIT);
	}
	
	ScoringSimilarPatientSearchAlgorithm(DbSessionFactory sessionFactory, int candidateLimit) {
		this.sessionFactory = sessionFactory;
		this.candidateLimit = candidateLimit;
	}
	
	@Override
	@Transactional(readOnly = true)
	public List<PatientAndMatchQuality> findSimilarPatients(Patient patient, Map<String, Object> otherDataPoints,
	        Double cutoff, Integer maxResults) {
		List<PatientAndMatchQuality> results = new ArrayList<>();
		for (Patient candidate : findCandidates(patient)) {
			PatientAndMatchQuality result = score(patient, candidate);
			if (cutoff == null || result.getScore() >= cutoff) {
				results.add(result);
			}
		}
		Collections.sort(results, PatientAndMatchQuality.BEST_FIRST);
		if (maxResults != null && results.size() > maxResults) {
			return new ArrayList<>(results.subList(0, Math.max(maxResults, 0)));
		}
		return results;
	}
	
	private PatientAndMatchQuality score(Patient searched, Patient candidate) {
		PatientFieldScorer.Comparison name = scorer.compareName(searched, candidate);
		PatientFieldScorer.Comparison gender = scorer.compareGender(searched, candidate);
		PatientFieldScorer.Comparison birthdate = scorer.compareBirthdate(searched, candidate);
		PatientFieldScorer.Comparison address = scorer.compareAddress(searched, candidate);
		
		List<String> matchedFields = new ArrayList<>();
		List<FieldMatchResult> fieldResults = new ArrayList<>();
		double score = 0;
		score += add(FieldMatchResult.NAME, name, matchedFields, fieldResults);
		score += add(FieldMatchResult.GENDER, gender, matchedFields, fieldResults);
		score += add(FieldMatchResult.BIRTHDATE, birthdate, matchedFields, fieldResults);
		score += add(FieldMatchResult.ADDRESS, address, matchedFields, fieldResults);
		return new PatientAndMatchQuality(candidate, score, matchedFields, fieldResults);
	}
	
	private double add(String field, PatientFieldScorer.Comparison comparison, List<String> matchedFields,
	        List<FieldMatchResult> fieldResults) {
		matchedFields.addAll(comparison.getMatchedFields());
		fieldResults.add(new FieldMatchResult(field, comparison.getStatus(), comparison.getPoints()));
		return comparison.getPoints();
	}
	
	/**
	 * Finds non-voided patients with a non-voided name that starts with any typed name part. Returns
	 * nothing unless gender and birthdate are typed and a given or family name has at least two
	 * characters. The middle name has no minimum length. Case handling follows the database collation.
	 * The query keeps the first {@code candidateLimit} rows by ascending patient id, so when more rows
	 * match, the newest patients are not scored.
	 */
	@SuppressWarnings("unchecked")
	List<Patient> findCandidates(Patient searched) {
		PersonName name = searched.getPersonName();
		if (name == null || StringUtils.isBlank(searched.getGender()) || searched.getBirthdate() == null) {
			return Collections.emptyList();
		}
		if (StringUtils.trimToEmpty(name.getGivenName()).length() < MIN_NAME_LENGTH
		        && StringUtils.trimToEmpty(name.getFamilyName()).length() < MIN_NAME_LENGTH) {
			return Collections.emptyList();
		}
		
		Criteria criteria = sessionFactory.getCurrentSession().createCriteria(Patient.class);
		criteria.add(Restrictions.eq("voided", false));
		criteria.createAlias("names", "names");
		criteria.add(Restrictions.eq("names.voided", false));
		
		Disjunction or = Restrictions.disjunction();
		addPrefix(or, "names.givenName", name.getGivenName());
		addPrefix(or, "names.middleName", name.getMiddleName());
		addPrefix(or, "names.familyName", name.getFamilyName());
		criteria.add(or);
		
		criteria.setResultTransformer(Criteria.DISTINCT_ROOT_ENTITY);
		criteria.setMaxResults(candidateLimit);
		criteria.addOrder(Order.asc("patientId"));
		return criteria.list();
	}
	
	private void addPrefix(Disjunction or, String property, String value) {
		if (StringUtils.isNotBlank(value)) {
			// escapeSqlWildcards also doubles quotes for SQL literals; the value is bound as a parameter, so undo that
			String escaped = HibernateUtil.escapeSqlWildcards(value.trim(), sessionFactory.getHibernateSessionFactory())
			        .replace("''", "'");
			or.add(Restrictions.like(property, escaped, MatchMode.START));
		}
	}
}
