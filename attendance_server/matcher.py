import numpy as np

def cosine_similarity(a, b):
    a = np.array(a, dtype=float)
    b = np.array(b, dtype=float)

    if np.linalg.norm(a) == 0 or np.linalg.norm(b) == 0:
        return -1

    return np.dot(a, b) / (np.linalg.norm(a) * np.linalg.norm(b))

def find_best_match(embedding, student_db, threshold=0.55):
    best_student = None
    best_score = -1

    for student in student_db:
        score = cosine_similarity(embedding, student["embedding"])
        if score > best_score:
            best_score = score
            best_student = student

    if best_score >= threshold:
        return best_student, best_score

    return None, best_score
