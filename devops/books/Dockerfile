FROM busybox:1.37
LABEL org.opencontainers.image.source="https://github.com/Big-Data-System-Management/stage_3"
LABEL org.opencontainers.image.description="Stage 3 books: the Gutenberg books of the benchmarks, as pg<book_id>.txt, with their ids in ids.txt"
COPY books/ /books/
RUN ls /books | sed -n 's/^pg\([0-9]*\)\.txt$/\1/p' | sort -n > /books/ids.txt
VOLUME /books
CMD ["true"]
