package net.openid.conformance.pagination;

import com.google.common.base.Strings;
import com.google.common.collect.Lists;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Sort.Order;

import java.util.function.BiFunction;
import java.util.function.Function;

public class PaginationRequest {

	@Schema(description = "DataTables echo counter; returned unchanged as 'draw' in the response so a client can match responses to requests")
	private int draw;

	@Schema(description = "0-based index of the first record to return; must be non-negative and a multiple of length "
		+ "(10 when length is 0 or unset). Invalid offsets return HTTP 400.", minimum = "0")
	private int start;

	@Schema(description = "Page size; 0 (or unset) means 10, values above 1000 are rejected")
	private int length;

	@Schema(description = "Free-text search term, matched with a MongoDB text search")
	private String search;

	@Schema(description = "Sort specification: a flat comma-separated list of column,direction pairs, e.g. 'started,desc'. Direction is 'asc' unless it is exactly 'desc'.", example = "started,desc")
	private String order;

	public int getDraw() {
		return draw;
	}

	public void setDraw(int draw) {
		this.draw = draw;
	}

	public int getStart() {
		return start;
	}

	public void setStart(int start) {
		this.start = start;
	}

	public int getLength() {
		return length;
	}

	public void setLength(int length) {
		if (length > 1000) {
			throw new RuntimeException("Page length in excess of 1000 entries requested.");
		}
		this.length = length;
	}

	public String getSearch() {
		return search;
	}

	public void setSearch(String search) {
		this.search = search;
	}

	public String getOrder() {
		return order;
	}

	public void setOrder(String order) {
		this.order = order;
	}

	/**
	 * How a searched-for term is handed to a listing query: quoted, so that it is one phrase
	 * rather than a set of words any of which would do.
	 *
	 * <p>Public and static because a bulk delete has to search for exactly what the listing it
	 * is deleting searched for. Two spellings of this would mean a delete that removes a
	 * different set from the one that was shown.
	 *
	 * @param search what the caller typed, or null
	 * @return that as a phrase, or null when nothing was searched for
	 */
	public static String searchTerm(String search) {
		return Strings.isNullOrEmpty(search) ? null : '"' + search + '"';
	}

	public <T> PaginationResponse<T> getSliceResponse(
			Function<Pageable, Slice<T>> queryAll,
			BiFunction<String, Pageable, Slice<T>> querySearch) {

		return getSliceResponse((term, pageable) -> term == null
				? queryAll.apply(pageable)
				: querySearch.apply(term, pageable));
	}

	/**
	 * @param query is given the term to search for - quoted, so that it is one phrase, or null
	 *              when nothing was searched for - and the page to return
	 * @return what it returned, in the paging envelope the listing endpoints answer with
	 */
	public <T> PaginationResponse<T> getSliceResponse(BiFunction<String, Pageable, Slice<T>> query) {

		Slice<T> results = query.apply(searchTerm(search), getPageable());

		int pageLength = length == 0 ? 10 : length;
		long syntheticCount = results.hasNext()
				? (long) start + pageLength + 1
				: (long) start + results.getNumberOfElements();

		return new PaginationResponse<>(draw,
				syntheticCount,
				syntheticCount,
				Lists.newArrayList(results));
	}

	public void validateStart() {
		int pageLength = length == 0 ? 10 : length;
		if (start < 0 || start % pageLength != 0) {
			throw new IllegalArgumentException("Page start must be non-negative and aligned to page length.");
		}
	}

	private Pageable getPageable() {
		validateStart();
		int l = length == 0 ? 10 : length;

		if (start < 0 || start % l != 0) {
			throw new IllegalArgumentException("Page start must be non-negative and aligned to page length.");
		}

		return PageRequest.of(start / l, l, getSort());
	}

	private Sort getSort() {

		Sort sort = Sort.unsorted();

		if (!Strings.isNullOrEmpty(order)) {
			String[] orderParts = order.split(",");
			for (int i = 0; i < orderParts.length; i += 2) {
				String column = orderParts[i].trim();
				if (column.isEmpty()) {
					continue;
				}
				String dir = (i + 1 < orderParts.length) ? orderParts[i + 1].trim() : "asc";
				Order order = dir.equals("desc") ? Sort.Order.desc(column) : Sort.Order.asc(column);
				sort = sort.and(Sort.by(order));
			}
		}

		return sort;
	}
}
