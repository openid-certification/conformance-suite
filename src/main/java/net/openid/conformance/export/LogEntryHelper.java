package net.openid.conformance.export;

import com.google.gson.Gson;
import org.bson.Document;

import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Template rendering helper for a single log entry
 * Methods that seem "unused" are used in templates.
 */
public class LogEntryHelper {
	public static final List<String> blockColors = List.of("#ef476f", "#118ab2", "#073b4c", "#6d597a", "#03045e",
		"#0077b6", "#7209b7", "#3a0ca3", "#8a817c", "#9a031e", "#5f0f40", "#8900f2");
	public static final Set<String> visibleFields = Set.of(
		"_id",
		"_class",	//old test results contain _class elements with 'com.mongodb.BasicDBObject' values
		"msg", "src", "time", "result", "requirements", "upload",
		"testOwner", "testId", "http", "blockId", "startBlock");

	public static final Map<String, String> specLinks;
	static final Map<String, String> specSectionLinks;

	// A requirement suffix of the form <section>-<numeric item>, e.g. "5.3.2.2-5". The item part
	// names a list item or paragraph for the reader; the published specs do not use it as that
	// item's fragment, so links target the section. Keep in step with static/lib/spec-links.js.
	private static final Pattern SECTION_WITH_ITEM = Pattern.compile("^([^-]+)-[0-9][0-9.-]*$");
	static{
		specLinks = new HashMap<>();
		specLinks.put("BrazilOB-", "https://openfinancebrasil.atlassian.net/wiki/spaces/OF/pages/245760001/EN+Open+Finance+Brasil+Financial-grade+API+Security+Profile+1.0+Implementers+Draft+3#section-");
		specLinks.put("BrazilOB22-", "https://openfinancebrasil.atlassian.net/wiki/spaces/OF/pages/1675395195/EN+Open+Finance+Brasil+Financial-grade+API+Security+Profile+-+v2.2.0#");
		specLinks.put("BrazilOBDCR-", "https://openfinancebrasil.atlassian.net/wiki/spaces/OF/pages/1334116474/EN+Open+Finance+Brasil+Dynamic+Client+Registration+-+v2.1.0#");
		specLinks.put("BrazilOPIN-", "https://br-openinsurance.github.io/areadesenvolvedor/files/Controles_técnicos_de_Segurança_da_Informação_3.0.pdf#");
		specLinks.put("BrazilCIBA-", "https://openfinancebrasil.atlassian.net/wiki/spaces/OF/pages/2092204111/EN+Open+Finance+Brasil+Client+Initiated+Backchannel+Authentication+-+v2.1.0-beta2#");
		specLinks.put("FAPI-R-", "https://openid.net/specs/openid-financial-api-part-1-ID2.html#rfc.section.");
		specLinks.put("FAPI-RW-", "https://openid.net/specs/openid-financial-api-part-2-ID2.html#rfc.section.");
		specLinks.put("FAPI1-BASE-", "https://openid.net/specs/openid-financial-api-part-1-1_0-final.html#rfc.section.");
		specLinks.put("FAPI1-ADV-", "https://openid.net/specs/openid-financial-api-part-2-1_0-final.html#rfc.section.");
		specLinks.put("FAPI2-SP-ID2-", "https://openid.net/specs/fapi-2_0-security-profile-ID2.html#section-");
		specLinks.put("FAPI2-SP-FINAL-", "https://openid.net/specs/fapi-security-profile-2_0-final.html#section-");
		specLinks.put("FAPI2-MS-ID1-", "https://openid.net/specs/fapi-2_0-message-signing-ID1.html#section-");
		specLinks.put("FAPI2-IMP-", "https://openid.bitbucket.io/fapi/fapi-2_0-implementation_advice.html#section-");
		specLinks.put("CIBA-", "https://openid.net/specs/openid-client-initiated-backchannel-authentication-core-1_0.html#rfc.section.");
		specLinks.put("FAPI-CIBA-", "https://openid.net/specs/openid-financial-api-ciba.html#rfc.section.");
		specLinks.put("GM-", "https://openid.net/specs/oauth-v2-grant-management.html#section-");
		specLinks.put("JARM-", "https://openid.net/specs/oauth-v2-jarm.html#section-");
		specLinks.put("OB-", "https://bitbucket.org/openid/obuk/src/b36035c22e96ce160524066c7fde9a45cbaeb949/uk-openbanking-security-profile.md?at=master&fileviewer=file-view-default#");
		specLinks.put("OBRW-", "https://openbanking.atlassian.net/wiki/spaces/DZ/pages/1077805207/Read+Write+Data+API+Specification+-+v3.1.2#");
		specLinks.put("OIDCC-", "https://openid.net/specs/openid-connect-core-1_0.html#rfc.section.");
		specLinks.put("OIDCR-", "https://openid.net/specs/openid-connect-registration-1_0.html#rfc.section.");
		specLinks.put("OAuth2-FP-", "https://openid.net/specs/oauth-v2-form-post-response-mode-1_0.html#rfc.section.");
		specLinks.put("OAuth2-iss-", "https://tools.ietf.org/html/rfc9207#section-");
		specLinks.put("RFC2585-", "https://tools.ietf.org/html/rfc2585#section-");
		specLinks.put("RFC3986-", "https://tools.ietf.org/html/rfc3986#section-");
		specLinks.put("RFC6749-", "https://tools.ietf.org/html/rfc6749#section-");
		specLinks.put("RFC6749A-", "https://tools.ietf.org/html/rfc6749#appendix-");
		specLinks.put("RFC6750-", "https://tools.ietf.org/html/rfc6750#section-");
		specLinks.put("RFC6819-", "https://tools.ietf.org/html/rfc6819#section-");
		specLinks.put("RFC7231-", "https://tools.ietf.org/html/rfc7231#section-");
		specLinks.put("RFC7517-", "https://tools.ietf.org/html/rfc7517#section-");
		specLinks.put("RFC7518-", "https://tools.ietf.org/html/rfc7518#section-");
		specLinks.put("RFC7519-", "https://tools.ietf.org/html/rfc7519#section-");
		specLinks.put("RFC7521-", "https://tools.ietf.org/html/rfc7521#section-");
		specLinks.put("RFC7523-", "https://tools.ietf.org/html/rfc7523#section-");
		specLinks.put("RFC7591-", "https://tools.ietf.org/html/rfc7591#section-");
		specLinks.put("RFC7592-", "https://tools.ietf.org/html/rfc7592#section-");
		specLinks.put("RFC7592A-", "https://tools.ietf.org/html/rfc7592#appendix-");
		specLinks.put("RFC7636-", "https://tools.ietf.org/html/rfc7636#section-");
		specLinks.put("RFC7662-", "https://tools.ietf.org/html/rfc7662#section-");
		specLinks.put("RFC8414-", "https://tools.ietf.org/html/rfc8414#section-");
		specLinks.put("RFC8417-", "https://tools.ietf.org/html/rfc8417#section-");
		specLinks.put("RFC8705-", "https://tools.ietf.org/html/rfc8705#section-");
		specLinks.put("RFC8707-", "https://tools.ietf.org/html/rfc8707#section-");
		specLinks.put("RFC8485-", "https://tools.ietf.org/html/rfc8485#section-");
		specLinks.put("RFC8935-", "https://tools.ietf.org/html/rfc8935#section-");
		specLinks.put("RFC8936-", "https://tools.ietf.org/html/rfc8936#section-");
		specLinks.put("RFC9110-", "https://tools.ietf.org/html/rfc9110#section-");
		specLinks.put("RFC9325-", "https://tools.ietf.org/html/rfc9325.html#section-");
		specLinks.put("RFC9325A-", "https://tools.ietf.org/html/rfc9325.html#appendix-");
		specLinks.put("RFC9493-", "https://tools.ietf.org/html/rfc9493#section-");
		specLinks.put("RFC9396-", "https://tools.ietf.org/html/rfc9396#section-");
		specLinks.put("RFC9728-", "https://tools.ietf.org/html/rfc9728#section-");
		specLinks.put("OBSP-", "https://openbanking.atlassian.net/wiki/spaces/DZ/pages/83919096/Open+Banking+Security+Profile+-+Implementer+s+Draft+v1.1.2#");
		specLinks.put("OAuth2-ATCA07-", "https://datatracker.ietf.org/doc/html/draft-ietf-oauth-attestation-based-client-auth-07#section-");
		specLinks.put("OAuth2-RT-", "https://openid.net/specs/oauth-v2-multiple-response-types-1_0.html#rfc.section.");
		specLinks.put("OID4VP-ID2-", "https://openid.net/specs/openid-4-verifiable-presentations-1_0-ID2.html#section.");
		specLinks.put("OID4VP-ID3-", "https://openid.net/specs/openid-4-verifiable-presentations-1_0-24.html#section.");
		specLinks.put("OID4VP-1FINAL-", "https://openid.net/specs/openid-4-verifiable-presentations-1_0.html#section-");
		specLinks.put("OID4VP-1FINALA-", "https://openid.net/specs/openid-4-verifiable-presentations-1_0.html#appendix-");
		specLinks.put("OID4VCI-1FINAL-", "https://openid.net/specs/openid-4-verifiable-credential-issuance-1_0.html#section-");
		specLinks.put("OID4VCI-1FINALA-", "https://openid.net/specs/openid-4-verifiable-credential-issuance-1_0.html#appendix-");
		specLinks.put("OpenID4VCI-", "https://github.com/openid/OpenID4VCI/issues/");
		specLinks.put("HAIP-", "https://openid.net/specs/openid4vc-high-assurance-interoperability-profile-1_0.html#section-");
		specLinks.put("HAIPA-", "https://openid.net/specs/openid4vc-high-assurance-interoperability-profile-1_0.html#appendix-");
		specLinks.put("OIDCD-", "https://openid.net/specs/openid-connect-discovery-1_0.html#rfc.section.");
		specLinks.put("OIDCBCL-", "https://openid.net/specs/openid-connect-backchannel-1_0.html#rfc.section.");
		specLinks.put("OIDCFCL-", "https://openid.net/specs/openid-connect-frontchannel-1_0.html#rfc.section.");
		specLinks.put("OIDCSM-", "https://openid.net/specs/openid-connect-session-1_0.html#rfc.section.");
		specLinks.put("OIDCRIL-", "https://openid.net/specs/openid-connect-rpinitiated-1_0.html#rfc.section.");
		specLinks.put("BCP195-", "https://tools.ietf.org/html/bcp195#section-");
		specLinks.put("ISO18013-5-", "https://www.iso.org/standard/69084.html#");
		specLinks.put("ISO18013-7-", "https://www.iso.org/standard/82772.html#");
		specLinks.put("ISO23220-2-", "https://www.iso.org/standard/86782.html#");
		specLinks.put("ISO23220-4-", "https://www.iso.org/standard/86785.html#");
		specLinks.put("PIDRULEBOOK-", "https://github.com/eu-digital-identity-wallet/eudi-doc-attestation-rulebooks-catalog/blob/main/rulebooks/pid/pid-rulebook.md#");
		specLinks.put("CDR-", "https://consumerdatastandardsaustralia.github.io/standards/#");
		specLinks.put("PAR-", "https://www.rfc-editor.org/rfc/rfc9126.html#section-");
		specLinks.put("JAR-", "https://www.rfc-editor.org/rfc/rfc9101.html#section-");
		specLinks.put("SDJWT-", "https://www.rfc-editor.org/rfc/rfc9901.html#section-");
		specLinks.put("SDJWTVC-", "https://www.ietf.org/archive/id/draft-ietf-oauth-sd-jwt-vc-13.html#section-");
		specLinks.put("OTSL-", "https://datatracker.ietf.org/doc/html/draft-ietf-oauth-status-list-15#section-");
		specLinks.put("IA-", "https://openid.net/specs/openid-connect-4-identity-assurance-1_0.html#section-");
		specLinks.put("IAVC-", "https://openid.net/specs/openid-ida-verified-claims-1_0.html#section-");
		specLinks.put("DPOP-", "https://www.rfc-editor.org/rfc/rfc9449#section-");
		specLinks.put("KSA", "https://ksaob.atlassian.net/wiki/spaces/KS20221101finalerrata1/pages/61014862/API+Security");
		// The FAPI2 KSA profile is not published at a stable public URL, so the PDF is kept under
		// version control. Exact key: the PDF has no per-requirement anchors, so a "KSA-OF-" prefix
		// entry would append a meaningless suffix.
		specLinks.put("KSA-OF-1", "https://gitlab.com/openid/conformance-suite/-/blob/master/library/profiles/ksa-2024.09.01-final-errata1/BRAS21-API%20Security-150626-150843.pdf");
		specLinks.put("OIDSSF-", "https://openid.net/specs/openid-sharedsignals-framework-1_0-final.html#section-");
		specLinks.put("CAEPIOP-", "https://openid.net/specs/openid-caep-interoperability-profile-1_0-01.html#section-");
		specLinks.put("OIDRISC-", "https://openid.net/specs/openid-risc-1_0-final.html#section-");
		specLinks.put("OIDCAEP-", "https://openid.net/specs/openid-caep-1_0-final.html#section-");
		specLinks.put("CID-SP-", "https://cdn.connectid.com.au/specifications/connectid-fapi-security-profile-03.html#section-");
		specLinks.put("CID-IDA-", "https://cdn.connectid.com.au/specifications/digitalid-identity-assurance-profile-06.html#section-");
		specLinks.put("CID-PURPOSE-", "https://cdn.connectid.com.au/specifications/oauth2-purpose-01.html#section-");
		specLinks.put("CID-CIBA-", "https://cdn.connectid.com.au/specifications/connectid-fapi-ciba-profile-02.html#section-");
		specLinks.put("OIDFED-", "https://openid.net/specs/openid-federation-1_0-final.html#section-");
		specLinks.put("CBUAE", "https://openfinanceuae.atlassian.net/wiki/spaces/standardsv1final/pages/151846988/Security+Profile+-+FAPI");
		specLinks.put("AUTHZEN-", "https://openid.net/specs/authorization-api-1_0-final.html#section-");
		specLinks.put("FAPI-ISSUES-", "https://bitbucket.org/openid/fapi/issues/");
		// The v1.1.0 consultation proposal, not yet in force; library/specs/cmf/ holds the text as fetched.
		specLinks.put("CMF-DCR-", "https://openfinancechile.atlassian.net/wiki/spaces/OFAC/pages/856490024/v1.1.0+-+Dynamic+Client+Registration#");
		specLinks.put("CMF-SP-", "https://openfinancechile.atlassian.net/wiki/spaces/OFAC/pages/435749300/v1.0.0+-+Perfil+de+Seguridad+del+Sistema+de+Finanzas+Abiertas#");
		// A consultation proposal with no version label; library/specs/cmf/ holds the text as fetched.
		specLinks.put("CMF-HTTPSIG-", "https://openfinancechile.atlassian.net/wiki/spaces/OFAC/pages/856490414/Actualizaci+n+Perfil+de+firma+de+mensajes+HTTP#");

		// Confluence heading fragments include the heading text, not only its section number. Keep
		// the requirement label separate from the published heading fragment so logs retain precise
		// requirement identifiers while links navigate to the corresponding section. Section labels
		// match exactly or use a hyphen-delimited requirement suffix, so nested entries do not depend
		// on insertion order and unrelated longer section numbers cannot match a shorter section.
		specSectionLinks = new LinkedHashMap<>();
		String brazilDcr = specLinks.get("BrazilOBDCR-");
		specSectionLinks.put("BrazilOBDCR-6.1", brazilDcr + "6.1.-Authorization-server");
		specSectionLinks.put("BrazilOBDCR-7.1.1", brazilDcr + "7.1.1.-Applying-Server-Defaults");
		specSectionLinks.put("BrazilOBDCR-7.1", brazilDcr + "7.1.-Authorization-server");
		specSectionLinks.put("BrazilOBDCR-9.3.2",
			brazilDcr + "9.3.2.-Client-Maintenance---GET-%2Fregister---PUT-%2Fregister---DELETE-%2Fregister");

		String cmfDcr = specLinks.get("CMF-DCR-");
		specSectionLinks.put("CMF-DCR-1", cmfDcr + "Descripci%C3%B3n-general");
		specSectionLinks.put("CMF-DCR-4.1", cmfDcr + "Registro-inicial-(RFC-7591)");
		specSectionLinks.put("CMF-DCR-5", cmfDcr + "Flujo-de-registro-DCR---POST-%2Fregister");
		specSectionLinks.put("CMF-DCR-5.2", cmfDcr + "Actualizaci%C3%B3n-de-registro-(RFC-7592)---DCM");
		specSectionLinks.put("CMF-DCR-6", cmfDcr + "Validaci%C3%B3n-del-Software-Statement-Assertion-(SSA)");
		specSectionLinks.put("CMF-DCR-7", cmfDcr + "Atributos-m%C3%ADnimos-del-registro-de-cliente");
		specSectionLinks.put("CMF-DCR-8", cmfDcr + "Requisitos-de-seguridad");

		String cmfSp = specLinks.get("CMF-SP-");
		// Every section: a heading the page repeats ("Requisitos") gets ".1", ".2", ... in page order.
		specSectionLinks.put("CMF-SP-1", cmfSp + "Introducci%C3%B3n");
		specSectionLinks.put("CMF-SP-1.1", cmfSp + "Normativas-de-referencia");
		specSectionLinks.put("CMF-SP-1.2", cmfSp + "%C3%8Dndice-de-abreviaturas");
		specSectionLinks.put("CMF-SP-2", cmfSp + "%C3%81mbito-y-Definiciones");
		specSectionLinks.put("CMF-SP-2.1", cmfSp + "Descripci%C3%B3n");
		specSectionLinks.put("CMF-SP-2.2", cmfSp + "Roles-del-SFA");
		specSectionLinks.put("CMF-SP-2.3", cmfSp + "Requisitos-normativos");
		specSectionLinks.put("CMF-SP-2.4", cmfSp + "Observaciones");
		specSectionLinks.put("CMF-SP-3", cmfSp + "Modelo-de-Atacante-y-Principios-de-Seguridad");
		specSectionLinks.put("CMF-SP-3.1", cmfSp + "Descripci%C3%B3n.1");
		specSectionLinks.put("CMF-SP-3.2", cmfSp + "Principios-de-seguridad-obligatorios");
		specSectionLinks.put("CMF-SP-3.3", cmfSp + "Requisitos-normativos.1");
		specSectionLinks.put("CMF-SP-4", cmfSp + "Perfil-de-Implementaci%C3%B3n");
		specSectionLinks.put("CMF-SP-4.1", cmfSp + "Descripci%C3%B3n.2");
		specSectionLinks.put("CMF-SP-4.1.1", cmfSp + "Requisitos-normativos-generales");
		specSectionLinks.put("CMF-SP-4.1.2", cmfSp + "Requisitos-de-seguridad-adoptados-para-el-Perfil-Chileno-de-Seguridad");
		specSectionLinks.put("CMF-SP-4.1.3", cmfSp + "Autenticaci%C3%B3n-Reforzada-de-Cliente-(Strong-customer-Authorization)-durante-las-operaciones-de-grant-management");
		specSectionLinks.put("CMF-SP-5", cmfSp + "Pushed-Authorization-Requests-(PAR)");
		specSectionLinks.put("CMF-SP-5.1", cmfSp + "Descripci%C3%B3n.3");
		specSectionLinks.put("CMF-SP-5.2", cmfSp + "Flujo-PAR-en-el-SFA");
		specSectionLinks.put("CMF-SP-5.3", cmfSp + "Requisitos");
		specSectionLinks.put("CMF-SP-6", cmfSp + "Autenticaci%C3%B3n-de-Clientes-y-mTLS");
		specSectionLinks.put("CMF-SP-6.1", cmfSp + "Descripci%C3%B3n.4");
		specSectionLinks.put("CMF-SP-6.2", cmfSp + "M%C3%A9todos-de-autenticaci%C3%B3n-permitidos");
		specSectionLinks.put("CMF-SP-6.3", cmfSp + "Requisitos.1");
		specSectionLinks.put("CMF-SP-7", cmfSp + "Scopes%2C-Claims-y-Rich-Authorization-Requests-(RAR)");
		specSectionLinks.put("CMF-SP-7.1", cmfSp + "Descripci%C3%B3n.5");
		specSectionLinks.put("CMF-SP-7.2", cmfSp + "Estructura-de-authorization_details");
		specSectionLinks.put("CMF-SP-7.3", cmfSp + "Ejemplo-de-solicitud-RAR");
		specSectionLinks.put("CMF-SP-7.4", cmfSp + "Requisitos.2");
		specSectionLinks.put("CMF-SP-8", cmfSp + "Consentimiento");
		specSectionLinks.put("CMF-SP-8.1", cmfSp + "Descripci%C3%B3n.6");
		specSectionLinks.put("CMF-SP-8.2", cmfSp + "Principios-del-consentimiento-en-el-SFA");
		specSectionLinks.put("CMF-SP-8.3", cmfSp + "Estados-de-un-consentimiento");
		specSectionLinks.put("CMF-SP-8.4", cmfSp + "Requisitos.3");
		specSectionLinks.put("CMF-SP-9", cmfSp + "Dynamic-Client-Registration-(DCR)");
		specSectionLinks.put("CMF-SP-9.1", cmfSp + "Descripci%C3%B3n.7");
		specSectionLinks.put("CMF-SP-9.2", cmfSp + "Elementos-principales-de-DCR");
		specSectionLinks.put("CMF-SP-9.3", cmfSp + "Flujo-DCR-en-el-SFA");
		specSectionLinks.put("CMF-SP-9.4", cmfSp + "Requisitos.4");
		specSectionLinks.put("CMF-SP-10", cmfSp + "Certificados-y-Confianza");
		specSectionLinks.put("CMF-SP-10.1", cmfSp + "Descripci%C3%B3n.8");
		specSectionLinks.put("CMF-SP-10.2", cmfSp + "Tipos-de-certificados-en-el-SFA");
		specSectionLinks.put("CMF-SP-10.3", cmfSp + "Requisitos.5");
		specSectionLinks.put("CMF-SP-11", cmfSp + "Eventos%2C-Revocaci%C3%B3n-y-Notificaci%C3%B3n");
		specSectionLinks.put("CMF-SP-11.1", cmfSp + "Descripci%C3%B3n.9");
		specSectionLinks.put("CMF-SP-11.2", cmfSp + "Tipos-de-eventos-de-revocaci%C3%B3n");
		specSectionLinks.put("CMF-SP-11.3", cmfSp + "Requisitos.6");

		String brazilCiba = specLinks.get("BrazilCIBA-");
		specSectionLinks.put("BrazilCIBA-6.2.2", brazilCiba + "6.2.2.-CIBA-delivery-modes");
		specSectionLinks.put("BrazilCIBA-6.2.3",
			brazilCiba + "6.2.3.-login_hint-parameter-and-user-identification");
		specSectionLinks.put("BrazilCIBA-6.2.4",
			brazilCiba + "6.2.4.-Client-registration-and-user_code-parameter");
		specSectionLinks.put("BrazilCIBA-6.2.5", brazilCiba + "6.2.5.-binding_message-parameter");
		specSectionLinks.put("BrazilCIBA-6.2.6",
			brazilCiba + "6.2.6.-requested_expiry-parameter-and-the-validity-period-of-the-" +
				"authentication-request-(expires_in)");
		specSectionLinks.put("BrazilCIBA-6.2.8",
			brazilCiba + "6.2.8.-PING-notifications-and-idempotency");
		specSectionLinks.put("BrazilCIBA-6.3.2", brazilCiba + "6.3.2.-Use-of-login_hint");
		specSectionLinks.put("BrazilCIBA-6.3.4.1",
			brazilCiba + "6.3.4.1.-Use-of-poll-mode-as-fallback");
		specSectionLinks.put("BrazilCIBA-6.3.4", brazilCiba + "6.3.4.-Support-for-ping-mode");
		specSectionLinks.put("BrazilCIBA-6.3.5",
			brazilCiba + "6.3.5.-Client-registration-and-user_code-parameter");
		specSectionLinks.put("BrazilCIBA-6.3.6", brazilCiba + "6.3.6.-binding_message-parameter");
		specSectionLinks.put("BrazilCIBA-6.3.7", brazilCiba + "6.3.7.-requested_expiry-parameter");
		specSectionLinks.put("BrazilCIBA-6.3.8",
			brazilCiba + "6.3.8.-Dynamic-client-registration-(DCR/DCM)");

		String brazilFapi22 = specLinks.get("BrazilOB22-");
		specSectionLinks.put("BrazilOB22-5.1.1", brazilFapi22 + "5.1.1.-ID-Token");
		specSectionLinks.put("BrazilOB22-5.1", brazilFapi22 + "5.1.-Authorization-Server");
		specSectionLinks.put("BrazilOB22-5.2", brazilFapi22 + "5.2.-Cliente-confidencial");
		specSectionLinks.put("BrazilOB22-6.2",
			brazilFapi22 + "6.2.-Signing-algorithm-considerations");
		specSectionLinks.put("BrazilOB22-6.3",
			brazilFapi22 + "6.3.-Encryption-algorithm-considerations");
	}

	/**
	 * Section requirements whose published fragment is not derivable from the section number,
	 * mapped to the full URL of that section. A requirement links here when it equals a key or
	 * starts with the key followed by a hyphen; these take precedence over {@link #specLinks}.
	 *
	 * @return read-only map of section requirement to section URL
	 */
	public static Map<String, String> getSpecSectionLinks() {
		return Collections.unmodifiableMap(specSectionLinks);
	}

	private Document logEntry;
	private Map<String, Object> more = new LinkedHashMap<>();
	private Object stackTrace = null;
	private Object causeStackTrace = null;
	private boolean doubleStackTrace;

	private Pattern jwtPattern = Pattern.compile("^(e[yw][a-zA-Z0-9_-]+)\\.([a-zA-Z0-9_-]+)\\.([a-zA-Z0-9_-]+)(\\.([a-zA-Z0-9_-]+)\\.([a-zA-Z0-9_-]+))?$");
	private Gson gson;

	public LogEntryHelper(Document logEntry, Gson collapsingGsonHttpMessageConverter) {
		this.logEntry = logEntry;
		this.gson = collapsingGsonHttpMessageConverter;
		for(String field : logEntry.keySet()) {
			if(!visibleFields.contains(field)) {
				//assume that there can be only 1 stack trace and 1 cause_stacktrace
				if("stacktrace".equals(field)) {
					this.stackTrace = logEntry.get(field);
				} else if("cause_stacktrace".equals(field)) {
					this.causeStackTrace = logEntry.get(field);
				}
				this.more.put(field, logEntry.get(field));
			}
		}
		if(this.stackTrace!=null && this.causeStackTrace!=null) {
			this.doubleStackTrace = true;
			//otherwise they would be printed twice
			this.more.remove("stacktrace");
			this.more.remove("cause_stacktrace");
		}
	}

	public Object get(String key) {
		return logEntry.get(key);
	}

	public String getMoreFieldType(String key, Object fieldValue) {
		if("img".equals(key)) {
			return "img";
		}
		if(fieldValue==null) {
			return "";
		}

		if(!isDoubleStackTrace() && ("stacktrace".equals(key) || "cause_stacktrace".equals(key))) {
			return "exception";
		}
		if(fieldValue instanceof Document doc) {
			if(doc.containsKey("verifiable_jws")) {
				return "verifiable_jws";
			}
			return "json";
		}
		if(fieldValue instanceof String) {
			if (isJwt(fieldValue))
			{
				return "jwt";
			}
			return "text";
		}
		if(fieldValue instanceof Number) {
			return "text";
		}
		//json encode by default
		return "json";
	}

	public boolean isJwt(Object value) {
		String str = String.valueOf(value);
		return jwtPattern.matcher(str).matches();
	}

	public String[] splitJwt(String jwtString) {
		return jwtString.split("\\.");
	}

	public void setMore(Map<String, Object> more)
	{
		this.more = more;
	}

	public Object getStackTrace()
	{
		return stackTrace;
	}

	public void setStackTrace(Object stackTrace)
	{
		this.stackTrace = stackTrace;
	}

	public Object getCauseStackTrace()
	{
		return causeStackTrace;
	}

	public void setCauseStackTrace(Object causeStackTrace)
	{
		this.causeStackTrace = causeStackTrace;
	}

	public boolean isDoubleStackTrace()
	{
		return doubleStackTrace;
	}

	public void setDoubleStackTrace(boolean doubleStackTrace)
	{
		this.doubleStackTrace = doubleStackTrace;
	}

	public Map<String, Object> getMore()
	{
		return more;
	}

	public String getTime() {
		Object timeObject = logEntry.get("time");
		Date timeAsDate = new Date(Long.valueOf(String.valueOf(timeObject)));
		TimeZone timeZone = TimeZone.getTimeZone("UTC");
		DateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH);
		dateFormat.setTimeZone(timeZone);
		String formatted = dateFormat.format(timeAsDate);
		return formatted;
	}

	public String formatJson(Object object) {
		return gson.toJson(object).trim();
	}

	public String getRequirementLink(String requirement) {
		for (Map.Entry<String, String> sectionLink : specSectionLinks.entrySet()) {
			String sectionRequirement = sectionLink.getKey();
			if (requirement.equals(sectionRequirement) || requirement.startsWith(sectionRequirement + "-")) {
				return sectionLink.getValue();
			}
		}
		// Longest prefix wins: KSA-OF-1 must not resolve through KSA.
		String prefix = "";
		for (String key : specLinks.keySet()) {
			if (requirement.startsWith(key) && key.length() > prefix.length()) {
				prefix = key;
			}
		}
		if (prefix.isEmpty()) {
			return "";
		}
		String suffix = requirement.substring(prefix.length());
		Matcher itemised = SECTION_WITH_ITEM.matcher(suffix);
		return specLinks.get(prefix) + (itemised.matches() ? itemised.group(1) : suffix);
	}

	public boolean isBeginNewBlock() {
		return logEntry.containsKey("blockId") && logEntry.containsKey("startBlock") && logEntry.getBoolean("startBlock");
	}

	public String getBlockColor() {
		Random random = new Random();
		int index = random.nextInt(blockColors.size());
		return blockColors.get(index);
	}

	public String getLogEntryResultClass() {
		String result = logEntry.getString("result");
		if(result==null || result.isEmpty()) {
			return "label result-unknown";
		}
		return "label result-" + result.toLowerCase(Locale.ENGLISH);
	}

	public String getLogEntryResult() {
		String result = logEntry.getString("result");
		if(result==null || result.isEmpty()) {
			return null;
		}
		return result;
	}
}
